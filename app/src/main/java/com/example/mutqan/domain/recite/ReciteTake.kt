package com.example.mutqan.domain.recite

/** A word as the listener names it: its surah, its verse and its place in the verse, all from 1. */
data class WordAt(val surah: Int, val ayah: Int, val word: Int)

/**
 * Our Mushaf's word ids for the listener's words. Both arrays go by verse id (0 is unused); [firstWord] has one entry more,
 * where a verse after the last would begin. The ids run on through the whole Quran, and a verse's number marker has one too,
 * after its last word. [openings]: which verses begin alike.
 */
class WordIds(private val surahOf: IntArray, private val firstWord: IntArray, val openings: Openings = Openings { emptyList() }) {
    private val firstAyah = IntArray(SURAHS + 2).also { first ->
        for (id in surahOf.size - 1 downTo 1) first[surahOf[id]] = id
    }

    /** The verse id, or 0 when there is no such verse. */
    fun ayahId(surah: Int, ayah: Int): Int {
        val first = firstAyah.getOrElse(surah) { 0 }
        val id = first + ayah - 1
        return if (first == 0 || ayah < 1 || surahOf.getOrElse(id) { 0 } != surah) 0 else id
    }

    /**
     * The word's id, or 0. The two count the words of every verse alike but one: in 37:130 «إل ياسين» is one word here and
     * two there, so a place past the verse's end is its last word.
     */
    fun of(at: WordAt): Int {
        val ayah = ayahId(at.surah, at.ayah)
        if (ayah == 0 || at.word < 1) return 0
        return (firstWord[ayah] + at.word - 1).coerceAtMost(lastOf(ayah))
    }

    fun firstOf(ayahId: Int): Int = firstWord[ayahId]

    /** The last word of verse [ayahId] that is read; its number marker comes after it. */
    fun lastOf(ayahId: Int): Int = firstWord[ayahId + 1] - 2

    /** The first word of the verse before [wordId]'s, or of its own when that begins the surah. */
    fun fromVerseBefore(wordId: Int): Int = ayahOf(wordId).let { firstOf(if (it > 1 && surahOf[it - 1] == surahOf[it]) it - 1 else it) }

    /** The first word of the verse [verses] before [wordId]'s, or of the first in its surah. */
    fun versesBefore(wordId: Int, verses: Int): Int = (1..verses).fold(firstOf(ayahOf(wordId))) { word, _ -> fromVerseBefore(word) }

    /** The words of the verse that comes after [wordId]'s, without its number; none after the last of all. */
    fun nextVerse(wordId: Int): IntRange =
        (ayahOf(wordId) + 1).let { if (it < firstWord.size - 1) firstWord[it]..lastOf(it) else IntRange.EMPTY }

    /** The first id that is no word any more. */
    val end: Int get() = firstWord.last()

    fun ayahOf(wordId: Int): Int {
        val i = firstWord.binarySearch(wordId, 1, firstWord.size)
        return if (i >= 0) i else -i - 2
    }

    fun isMarker(wordId: Int): Boolean = wordId == lastOf(ayahOf(wordId)) + 1

    fun endsSurah(wordId: Int): Boolean =
        ayahOf(wordId).let { wordId == lastOf(it) && surahOf.getOrElse(it + 1) { 0 } != surahOf[it] }

    fun isFirst(wordId: Int): Boolean = wordId == firstWord[ayahOf(wordId)]

    fun isLast(wordId: Int): Boolean = wordId == lastOf(ayahOf(wordId))

    fun isSameSurah(a: Int, b: Int): Boolean = surahOf[ayahOf(a)] == surahOf[ayahOf(b)]

    /** The word read before [wordId], which may be the last of the verse before; 0 before the first of all. */
    fun before(wordId: Int): Int = if (wordId > 1 && isMarker(wordId - 1)) wordId - 2 else wordId - 1

    fun after(wordId: Int): Int = if (isMarker(wordId + 1)) wordId + 2 else wordId + 1

    /** How many words, number markers left out. */
    fun count(words: IntRange): Int = words.count { !isMarker(it) }

    /**
     * Which two verses a reader may have mixed up who said the word [left] and went on elsewhere from the word [went]; the
     * likeliest first. They began the verse due as another begins, or went on after a verse as another like it goes on, or
     * left the one for the other within it.
     */
    fun mixUps(left: Int, went: Int): List<Pair<Int, Int>> {
        val here = ayahOf(left)
        val there = ayahOf(went)
        return buildList {
            if (left == lastOf(here)) {
                if (!nextVerse(left).isEmpty()) add(here + 1 to there)
                if (isFirst(went) && there > 1) add(here to there - 1)
            }
            add(here to there)
        }.filter { (a, b) -> a != b }
    }

    private companion object {
        const val SURAHS = 114
    }
}

/** [code] is what is stored: never change one. */
enum class ReviewKind(val code: Int) {
    /** A word or more that was passed over. */
    MISSED(0),
    /** Something else was heard in its place. */
    OTHER(1),
    /** Something was added at it. */
    EXTRA(2),
    /** The reader asked for it and was shown it. It is no mistake. */
    PROMPTED(3),
    /** The reader was silent for long before it, within a verse, and then found it by themselves. That is none either. */
    PAUSED(4);

    /** Something went wrong there. */
    val isSlip: Boolean get() = this <= EXTRA

    companion object {
        fun of(code: Int): ReviewKind? = entries.firstOrNull { it.code == code }
    }
}

/** How far a mark can be trusted. */
enum class Certainty {
    /** Something else was heard a moment ago. It is tinted, and may go again: it is not kept, and nobody is told. */
    PASSING,
    /** A gap the app saw, of which the listener says nothing. It is kept, but the phone stays quiet. */
    LIKELY,
    /** It has stood for a while, or the listener confirmed it: the reader is told. */
    SURE
}

/** What to look at again: the words [firstWordId] to [lastWordId]. */
data class ReviewItem(
    val kind: ReviewKind,
    val firstWordId: Int,
    val lastWordId: Int,
    val certainty: Certainty = Certainty.SURE
) {
    val sure: Boolean get() = certainty == Certainty.SURE

    fun touches(other: ReviewItem): Boolean = firstWordId <= other.lastWordId && other.firstWordId <= lastWordId
}

/** What the listener says as the recitation goes on, with no more of it than the page needs. */
sealed interface Heard {
    /**
     * The words [from] to [to] have been heard; [withdrawn] were thought to be and are not. [off]: how much of what was
     * heard does not fit them, 0 to 1.
     */
    data class Place(
        val from: WordAt,
        val to: WordAt,
        val withdrawn: List<WordAt> = emptyList(),
        val off: Double = 0.0
    ) : Heard

    /**
     * A possible mistake at [at]. It counts once [sure]; [over] says it was none, since the reader put it right, or that it
     * could not be judged ([unjudged]). [id] is the same each time it is spoken of. [closing]: what was heard there is
     * «صدق الله العظيم». [sounds]: what was heard and what was due, null when nothing was heard there.
     */
    data class Doubt(
        val id: String,
        val kind: ReviewKind,
        val at: WordAt,
        val sure: Boolean,
        val over: Boolean,
        val closing: Boolean = false,
        val sounds: Sounds? = null,
        val unjudged: Boolean = false
    ) : Heard {
        companion object {
            /**
             * What the listener's checker reports, in its own words; null for what the page does not speak of (vowels, letters,
             * tajweed). [due] and [heard] are the sounds it expected and those it got.
             */
            fun of(id: String, at: WordAt, errorClass: String, state: String, isDue: Boolean, due: String?, heard: String?): Doubt? {
                val kind = when (errorClass) {
                    "omitted_word", "skipped_passage" -> ReviewKind.MISSED
                    "wrong_word" -> ReviewKind.OTHER
                    "added_word" -> ReviewKind.EXTRA
                    else -> return null
                }
                val whole = errorClass != "wrong_word" || due == null || heard == null || heard + NUN != due
                val sure = whole && (state == "confirmed" || isDue)
                val closing = heard != null && isClosing(heard, due.orEmpty())
                val sounds = if (due.isNullOrEmpty() || heard.isNullOrEmpty()) null else Sounds(due, heard)
                val over = !sure && (state != "suspected" || !whole)
                return Doubt(id, kind, at, sure, over, closing, sounds, unjudged = over && whole && state == "uncertain")
            }

            /** The ن of a tanween. The listener often misses it before a hamza, and a word is no other for want of it. */
            private const val NUN = "\u0646"

            /** Some verses have these words themselves. */
            private fun isClosing(heard: String, due: String): Boolean =
                (heard.startsWith(SADA) || SADAQA_ALLAH.any { it in heard }) && SADA !in due

            /**
             * «صدق الله العظيم» as the listener writes its sounds. How it begins, `sada`, and parts of it, `adaq` and `daqal`
             * (that ل is a heavy one, but in an ordinary speaking voice it may not be heard as one).
             */
            private const val SADA = "\u0635a\u062Fa"
            private val SADAQA_ALLAH = listOf("a\u062Fa\u0642", "\u062Fa\u0642a\u0644", "\u062Fa\u0642a\u026B")
        }
    }

    /** So much has been listened to since the start, the reader's voice was in [voicedMs] of it, and has been silent for [quietMs]. */
    data class Time(val ms: Long, val voicedMs: Long, val quietMs: Long = 0) : Heard
}

/**
 * One recitation as heard so far. What was recited is [read] (word ids, the number marker of a finished verse with them) and
 * is shown on the covered page. What was passed over stays covered, so the reader can still go back and say it.
 *
 * The listener names a word at its first sounds, which on a long madd is seconds before its end. To show it then would give
 * it away, so the word being said ([saying]) is not [shown] until the next one begins or the voice stops.
 *
 * From memory the order is what counts. The listener names the place of whatever it hears, so a wrong word that stands
 * elsewhere is heard there: it is not shown there unless the reader goes on from it for a while ([HELD_FAR]). And words
 * that were not heard while the reader went on past them are something to look at, whatever the listener makes of them.
 *
 * When the reader leaves for another surah, the listener first stretches the old place by a word or more that does not fit.
 * So a word that adds to what does not fit waits until those after it fit ([Fit]).
 *
 * The listener is sure of a mistake only once the reader has gone on past it. A reader who stops at a wrong word, or says
 * others, would be told nothing; so the word due is marked once something else has been heard for a moment ([Slip]), and the
 * mark goes when that word is said.
 *
 * What is seen so quickly is often wrong: of 28 such marks in faultless recitation the listener itself held 1. So the place
 * is only tinted at first. The reader is told ([Certainty.SURE]) once it has stood for [SURE_MS] or the listener confirms it.
 * When the listener takes its doubt back that clock stops, but the tint stays until the word is said or passed over: it often
 * comes back to its doubt a moment later, and a mark that blinks is worse than one that waits.
 *
 * The listener judges a word by those after it. After a verse's last word these are of the next verse, and it often gives up on
 * a doubt that was right: so there, one it cannot judge counts ([isLeftAtEnd]).
 *
 * Many end with «صدق الله العظيم», wherever they stop. To the listener that is a wrong start of the next verse, which the
 * reader never began: it leaves no mark there.
 *
 * A reader who is stuck may ask for the next word ([prompt]). It is shown before it is said, and from then on it is not
 * marked, whatever is said there: nothing about it comes from memory any more.
 *
 * With a [Sheikh] the recitation stays where it is ([stays]): a reader who goes on elsewhere, or past more words than the listener
 * may have missed, is not followed, it is only counted ([strays]), and he can have them say a word again ([backTo]).
 *
 * Who says words again that are shown already is followed there ([here]). They come back to the word due by themselves.
 */
class ReciteTake private constructor(private val ids: WordIds, private val now: Now) {

    private data class Now(
        val read: Set<Int> = emptySet(),
        val doubts: Map<String, Doubted> = emptyMap(),
        /** Where the reader last went on after a jump, and the earliest word heard: nothing before it is a mistake. */
        val stretch: Int = 0,
        val earliest: Int = Int.MAX_VALUE,
        val at: Int = 0,
        /** Words heard out of order, not shown so far; [strayed]: and others before them, elsewhere. */
        val held: IntRange? = null,
        val strayed: Boolean = false,
        val fit: Fit? = null,
        /** The one of the stretch heard before that, which the listener may come back to. */
        val fitBefore: Fit? = null,
        /** The place last heard, when it goes on in order and waits for the words after it to fit. */
        val waits: Heard.Place? = null,
        val slip: Slip? = null,
        /** The last place heard, and how much voice there had been by then (null until told). */
        val place: Pair<Int, Int>? = null,
        val voice: Long? = null,
        /** The word begun and not finished, 0 when there is none, and since when (null until told). */
        val saying: Int = 0,
        val sayingSince: Long? = null,
        val moves: Int = 0,
        val went: Int = 0,
        /** Not null just after going back; what had been said there before; and the listener's doubts that came of going back. */
        val rest: Rest? = null,
        val done: IntRange = IntRange.EMPTY,
        /** Until a word is heard: the words before those shown to go on from, which the reader may begin with as well. */
        val lead: IntRange = IntRange.EMPTY,
        val past: Set<String> = emptySet(),
        /** The last word of the verse after which the reader closed with «صدق الله العظيم», 0 when they have not. */
        val closed: Int = 0,
        /** The words the reader asked for, the latest last, and those that were due when they had been silent for [LOST_MS]. */
        val prompted: Set<Int> = emptySet(),
        val waited: Set<Int> = emptySet(),
        /** The recitation stays where it is, once the reader is known to be there ([anchored]): so many words in a row were heard. */
        val stays: Boolean = false,
        val anchored: Boolean = false,
        val strays: Int = 0,
        val strayedTo: Int = 0,
        /** The word to be said again, and up to where the reader may go on instead, since they were just told what is there. */
        val must: IntRange = IntRange.EMPTY,
        /** The word that was found to have been said after all: it is not doubted again. */
        val granted: Int = 0,
        /** Words just recited to the reader, who joined in after them: they are not left out. [half]: nor said wrong, they were being said already. */
        val joined: IntRange = IntRange.EMPTY,
        val half: Boolean = false,
        /** The last word they may join in with, as long as they have said none from before the one due. */
        val upTo: Int = 0,
        /** The word last heard of those that are shown already, 0 when the reader is not saying any of them again. */
        val here: Int = 0,
        /** The word they had come to when they went back, 0 when they have come to it again. */
        val turned: Int = 0
    ) {
        /** The reader has gone on elsewhere, from [word] on. */
        fun moved(word: Int) = copy(moves = moves + 1, went = word)
    }

    /**
     * After going back, the voice may still be ending what it said elsewhere. Until it has stopped ([quiet]) and begins
     * again, or for a few seconds [since] going back, only what goes on from here counts.
     */
    private data class Rest(val since: Long? = null, val quiet: Boolean = false)

    /**
     * [own]: not the listener's, but a gap seen here, first at [since] (null until told), which counts once it has [stood] for
     * [GAP_MS]. [tinted]: something else had been heard at its first word, so that one was tinted already. [open]: the listener
     * is sure of it, but they may be saying another verse again ([maybeAgain]); that has shown by [ALIKE_MS] after [since].
     */
    private data class Doubted(
        val kind: ReviewKind,
        val word: Int,
        val sure: Boolean,
        val own: Boolean = false,
        val since: Long? = null,
        val stood: Boolean = false,
        val tinted: Boolean = false,
        val open: Boolean = false
    ) {
        val shows: Boolean get() = sure || stood || tinted
        val certainty: Certainty get() = if (sure) Certainty.SURE else if (stood) Certainty.LIKELY else Certainty.PASSING
    }

    /**
     * How well the stretch from [start] fitted when last heard: [off] in words, and how many times running it got no worse.
     * [first]: nothing had been heard before since the reader went back.
     */
    private class Fit(val start: Int, val words: Int, val off: Double, val worse: Double, val steady: Int, val first: Boolean = false)

    /**
     * Something else was heard where [word] was due, first at [since] (null until told); [doubt]: only the listener's suspicion
     * says so. [calmed]: it was tinted, and then the listener took its suspicion back. [short]: nothing else was heard, but the
     * reader stopped one word before the verse's end.
     */
    private data class Slip(
        val word: Int,
        val doubt: String?,
        val since: Long? = null,
        val shown: Boolean = false,
        val sure: Boolean = false,
        val calmed: Boolean = false,
        val short: Boolean = false
    ) {
        /** The listener thinks better of it: not to be told, unless something else is heard there again. */
        fun takenBack(): Slip? = if (sure) this else if (shown) copy(doubt = null, since = null, calmed = true) else null
    }

    /**
     * [cue]: words the page shows, which the reader is to go on from: the word after them is due. [stays]: they are not followed
     * elsewhere.
     */
    constructor(ids: WordIds, cue: IntRange = IntRange.EMPTY, stays: Boolean = false) : this(
        ids,
        if (cue.isEmpty()) Now(stays = stays)
        else Now(
            stays = stays, anchored = stays,
            read = cue.toSet(), stretch = cue.first, earliest = cue.first,
            at = if (ids.isMarker(cue.last)) cue.last - 1 else cue.last, done = cue,
            lead = ids.fromVerseBefore(cue.first) until cue.first
        )
    )

    /** The words recited, with the one being said. */
    val read: Set<Int> get() = now.read

    /** The word that has begun and is not finished, 0 when there is none. */
    val saying: Int get() = now.saying

    /** The words said to their end: [read] without [saying], and without the number of the verse that it ends. */
    val shown: Set<Int> by lazy {
        when {
            saying == 0 -> read
            ids.isMarker(saying + 1) -> read - setOf(saying, saying + 1)
            else -> read - saying
        }
    }

    /** The word reached, 0 before any is heard. */
    val at: Int get() = now.at

    /** The word the reader is saying again of those shown already, 0 when they are not. */
    val here: Int get() = now.here

    /** The reader has gone back to words before [word] already, and will come to it again. */
    fun isBackBefore(word: Int): Boolean = (if (here != 0) here else at).let { it != 0 && it < ids.before(word) }

    /** How many times the reader went on elsewhere: not the next word, nor a little ahead of it. */
    val moves: Int get() = now.moves

    /** The first word they said there, the last time they did; 0 before. */
    val went: Int get() = now.went

    /** How many times a reader who is not followed went on elsewhere, and the first word they said there the last time. */
    val strays: Int get() = now.strays
    val strayedTo: Int get() = now.strayedTo

    /** The word to be said next, 0 before any is heard. */
    val due: Int get() = if (!now.must.isEmpty()) now.must.first else if (at == 0) 0 else ids.after(at)

    /** All that was heard since [before] went on from there in order and without a gap, and nothing in it is in doubt. */
    fun isWellSince(before: ReciteTake): Boolean =
        (before.at + 1..at).all { it in read || ids.isMarker(it) } && now.slip == null && now.held == null &&
            strays == before.strays && moves == before.moves && now.doubts.keys.all { it in before.now.doubts }

    /** The words shown to the reader because they asked, the latest last. */
    val prompted: Set<Int> get() = now.prompted

    /** The word due has been shown to the reader, and they have not said it yet. */
    val isPrompted: Boolean get() = if (at == 0) prompted.isNotEmpty() else ids.after(at) in prompted

    /** The reader has been silent for long in the middle of a verse: they may want to be told the next word. */
    val isStuck: Boolean get() = at != 0 && !isPrompted && ids.after(at) in now.waited

    /** The words the reader was silent before for long and then said by themselves. */
    val paused: List<Int> get() = now.waited.filter { it in read && it !in prompted }

    /** The reader has said «صدق الله العظيم» and not gone on since. */
    val closed: Boolean get() = now.closed != 0

    /** What to look at again, in the order of the Mushaf. */
    val review: List<ReviewItem> by lazy {
        buildList {
            val furthest = read.maxOrNull() ?: 0
            val slip = now.slip?.takeIf { it.shown }
                ?.let { Doubted(if (it.short) ReviewKind.MISSED else ReviewKind.OTHER, it.word, it.sure, own = true) }
            val marks = (now.doubts.values.filter { it.shows } + listOfNotNull(slip))
                .filter { !(it.own && it.word in read) && cameTo(it.word) }
            val ends = HashMap<ReviewKind, Int>()
            for (d in marks.sortedWith(compareBy({ it.word }, { -it.certainty.ordinal }, { it.kind }))) {
                val end = if (d.kind == ReviewKind.MISSED || d.own && d !== slip) gapEnd(d.word, furthest) else d.word
                // The listener's own word on it says more.
                if (d.own && marks.any { !it.own && it.word in d.word..end }) continue
                // Two doubts within one gap are the one gap.
                if (d.word <= (ends[d.kind] ?: 0)) continue
                ends[d.kind] = end
                val first = (d.word..end).firstOrNull { it !in prompted && !ids.isMarker(it) } ?: continue
                // So much was not forgotten: the reader went on elsewhere, and left the order at its first word.
                add(ReviewItem(d.kind, first, if (ids.count(first..end) > LEAP) first else end, d.certainty))
            }
        }
    }

    /**
     * The latest of [review] that is sure, and was not [before]. The same place may be told of in other words a moment later
     * (its gap grows, the listener says more): that is not news.
     */
    fun newsSince(before: ReciteTake): ReviewItem? =
        review.lastOrNull { item -> item.sure && before.review.none { it.sure && it.touches(item) } }

    /** The words of [review], for marking them on the page; [unsureWords] are those nobody was told of. */
    val reviewWords: Set<Int> by lazy { review.flatMapTo(HashSet()) { it.firstWordId..it.lastWordId } }
    val unsureWords: Set<Int> by lazy {
        reviewWords - review.filter { it.sure }.flatMapTo(HashSet()) { it.firstWordId..it.lastWordId }
    }

    val wordsRead: Int by lazy { read.count { !ids.isMarker(it) } }

    fun hear(heard: Heard): ReciteTake = when (heard) {
        is Heard.Place -> reach(heard)
        is Heard.Doubt -> doubt(heard)
        is Heard.Time -> (if (heard.quietMs >= PAUSE_MS) settled() else this).finished(heard).rested(heard).passed(heard).stood(heard).stopped(heard).waited(heard)
    }

    /**
     * The reader asks for the next word, which is [first] when nothing was heard yet. Each time they ask it is one more: the
     * first that is not on the page yet.
     */
    fun prompt(first: Int): ReciteTake {
        val word = generateSequence(if (at == 0) first else ids.after(at)) { ids.after(it) }
            .first { it >= ids.end || it !in prompted && it !in read }
        return if (word in 1 until ids.end) with(now.copy(prompted = prompted + word)) else this
    }

    /**
     * Nothing more will be heard. The word being said is taken as finished, and a gap just seen is tinted, since there is no
     * more time to wait. A word that was due and not yet sure to have gone wrong was never recited: it goes. But the last word
     * of a verse alone is not where anyone stops: the reader is asked about it.
     */
    fun ended(): ReciteTake {
        val settled = settled()
        if (settled !== this) return settled.ended()
        val said = finished()
        val slip = now.slip?.takeIf { it.sure || it.short } ?: short()
        val gaps = now.doubts.filterValues { it.own && !it.shows }
        if (slip == now.slip && gaps.isEmpty()) return said
        return with(said.now.copy(slip = slip, doubts = now.doubts + gaps.mapValues { it.value.copy(tinted = true) }))
    }

    private fun finished(): ReciteTake = if (saying == 0) this else with(now.copy(saying = 0, sayingSince = null))

    /**
     * The reader goes back to where they were, and [word] is the last one they said there: the next word is due again, and
     * shows at once. 0 when they had said nothing there; it is then as at the start. What was said elsewhere stays said.
     */
    fun backAt(word: Int): ReciteTake {
        val stretch = generateSequence(word) { ids.before(it) }.takeWhile { it in read }.lastOrNull() ?: 0
        return with(
            Now(
                read = read, doubts = now.doubts, stretch = stretch, earliest = now.earliest, at = word,
                moves = now.moves, went = now.went, rest = Rest(), done = if (word == 0) IntRange.EMPTY else stretch..word,
                past = now.past, prompted = prompted, waited = now.waited,
                stays = now.stays, anchored = now.anchored, strays = now.strays, strayedTo = now.strayedTo, granted = now.granted
            )
        )
    }

    /**
     * The reader is to say [word] again: what they said from there on counts no more. They may begin a little before it. When
     * the words up to [given] have just been recited to them, they may go on from any of these, or after them.
     */
    fun backTo(word: Int, given: Int = 0): ReciteTake {
        // What the listener before this one held to be left out, and is shown as said, nobody can take back any more.
        val again = now.doubts.filterValues { it.word >= word || it.own || it.kind == ReviewKind.MISSED && it.word in read }.keys
        // They may have gone back before it already.
        val came = if (now.turned > at && ids.count(word..now.turned) <= PASSED) now.turned else at
        val kept = if (came < word) read else read - (word..came + 1).toSet()
        val known = now.anchored || at != 0 && ids.count(now.stretch until word) >= HELD_SOON
        val back = with(now.copy(read = kept, doubts = now.doubts - again, past = now.past + again)).backAt(ids.before(word)).now
        val first = if (back.stretch == 0) word else back.stretch
        return with(
            back.copy(
                must = word..(if (given == 0) word else ids.after(given)), joined = IntRange.EMPTY, half = false,
                upTo = if (given == 0) 0 else ids.after(given), lead = ids.fromVerseBefore(first) until first, rest = null,
                anchored = now.stays && known
            )
        )
    }

    /**
     * The reader had begun while it was still being recited to them, when nothing is listened to: their first words were heard in
     * part or not at all, and are not held against them.
     */
    fun begunAlready(): ReciteTake {
        if (now.must.isEmpty()) return this
        val last = (1..UNHEARD).fold(now.must.last) { word, _ -> if (word >= ids.end) word else ids.after(word) }
        return with(now.copy(must = now.must.first..last, upTo = last, joined = now.must.first..now.must.first, half = true))
    }

    /** A new listening was given what had been recited before, up to [place]: how well that fits is where it goes on from. */
    fun afresh(place: Heard.Place): ReciteTake {
        val start = ids.of(place.from)
        val to = ids.of(place.to)
        if (start == 0 || to < start || to !in read) return this
        val words = ids.count(start..to)
        return with(now.copy(fit = Fit(start, words, off = place.off * words, worse = 0.0, steady = 1)))
    }

    /** The reader may go on from here as they like. */
    fun letGo(): ReciteTake = if (now.must.isEmpty()) this else with(now.copy(must = IntRange.EMPTY))

    /** They had said [word] after all, which was due, and those up to [on], where they went on. */
    fun saidAll(word: Int, on: Int): ReciteTake {
        val last = if (at >= word || on == 0) word else maxOf(word, ids.before(on))
        val end = if (ids.isLast(last)) last + 1 else last
        val cleared = now.doubts.filterValues { it.word in word - BESIDE..last }.keys
        return with(
            now.copy(
                read = read + (word..end), at = maxOf(at, last), must = IntRange.EMPTY, held = null, slip = null,
                doubts = now.doubts - cleared, past = now.past + cleared, granted = word
            )
        )
    }

    /** [settled]: no words will come to show whether it fits. */
    private fun reach(place: Heard.Place, settled: Boolean = false): ReciteTake {
        val start = ids.of(place.from)
        val to = ids.of(place.to)
        if (start == 0 || to < start) return this
        if (now.closed != 0) return if (goesOn(to, place.off)) with(now.copy(closed = 0)).reach(place) else this
        val none = now.doubts.filterValues { it.open && ids.ayahOf(it.word) != ids.ayahOf(to) }.keys
        if (none.isNotEmpty()) return with(now.copy(doubts = now.doubts - none, past = now.past + none)).reach(place, settled)
        parted(start, to)?.let { return it.reach(place, settled) }
        sayingAgain(to)?.let { return with(now.copy(here = it, waits = null, held = null, slip = null, place = start to to, voice = now.voice.takeIf { now.place == start to to })) }
        if (now.rest != null) {
            val goesOn = if (at == 0) start !in read && ids.before(start) !in read else start in now.stretch..ids.after(at)
            if (!goesOn) return this
        }
        // What was said before the word due was heard by the listening before this one: that this one is not sure of it says nothing.
        val gone = if (place.withdrawn.isEmpty()) emptySet() else place.withdrawn.map { ids.of(it) }.filterTo(HashSet()) { now.must.isEmpty() || it >= now.must.first }
        val kept = read - gone
        val fit = fitOf(start, to, place.off)
        val spot = start to to
        // Who begins before the word that was recited to them has to say it. The place they had come to may only be named once more.
        val begunBefore = to < now.must.first && to != at
        val again = start in kept && to in kept
        val here = when {
            !again -> 0
            to == at -> if (now.here == 0) 0 else to
            // One word alone may only sound like one of those said before.
            ids.count(start..to) >= HELD_NEAR || ids.isFirst(start) -> to
            else -> now.here
        }
        // They say the last words again, as after a breath: that was what had been heard in place of the word due.
        val over = start in kept && start <= at && ids.count(start..at) <= SAID_OVER && place.off <= CLEAR && now.fit != null && now.fit.start != start
        val heard = now.copy(
            read = kept, fit = fit, fitBefore = if (now.fit?.start == fit.start) now.fitBefore else now.fit, waits = null, place = spot, here = here, voice = now.voice.takeIf { spot == now.place },
            upTo = if (begunBefore) 0 else now.upTo, must = if (begunBefore) now.must.first..now.must.first else now.must
        )
        // It goes on from words held before.
        val held = now.held
        val joins = held != null && start !in kept && start > held.first && (start in held || ids.before(start) == held.last)
        val from = if (held != null && joins) held.first else start
        val inOrder = from in kept || ids.before(from) in kept
        val runsUp = !inOrder && from !in now.lead && isRunUp(from)
        val leads = !inOrder && from in now.lead || runsUp
        val goesOn = inOrder && at < to && at >= ids.before(from)
        val far = now.stays && now.anchored && !leads && !goesOn && to < runUp() && (from..to).any { it !in kept && !ids.isMarker(it) }
        val enough = when {
            far -> HELD_FAR
            runsUp || now.half && joinsIn(from) -> HELD_SOON
            at == 0 || kept.isEmpty() || leads ->
                if (ids.isFirst(from)) 1
                // Whoever is not followed later must not be begun with at a place that somebody else may have said.
                else if (now.stays && !leads && place.off > CLEAR) HELD_UNCLEAR
                else HELD_NEAR
            inOrder -> 1
            joinsIn(from) || from > at && ids.count(at + 1 until from) <= NEAR && !isPast(from) -> HELD_NEAR
            place.off <= CLEAR -> HELD_FAR
            else -> HELD_UNCLEAR
        }
        val words = ids.count(from..to)
        val elsewhere = now.strayed || (held != null && held.first != from)
        if (words < enough) return with(heard.copy(held = from..to, strayed = elsewhere, slip = slipped()))
        if (isAway(from, far, inOrder || leads)) return with(heard.copy(held = null, strayed = false, slip = null, strays = now.strays + 1, strayedTo = from))
        // A word or two said over, or a wrong word that stands in what was read: the reader has not moved there.
        // Words said before can be elsewhere too, when the reader came back from there: then it is no saying over.
        val apart = at != 0 && (minOf(to, at) + 1 until maxOf(to, at)).any { it !in kept && it !in from..to }
        // But who went back further before, and is on the way through these again, does go on.
        if (words < SAID_OVER && to != at && !goesOn && (from..to).all { it in kept }) {
            // Who is to say a word again begins a little before it. And who says others again says nothing else than the word due.
            val slip = if (!now.must.isEmpty()) null else if (apart) slipped() else now.slip?.takeIf { here == 0 && !over || it.sure }
            return with(heard.copy(held = null, strayed = true, slip = slip))
        }
        if (inOrder && !settled && fit.steady < (if (place.off <= CLEAR) 1 else 2)) {
            return with(if (fit.worse >= MISFIT) heard.copy(slip = slipped()) else heard.copy(waits = place))
        }
        // The word to be said again went wrong again, though those after it fit.
        if (inOrder && isSpoilt(start, to)) return with(heard.copy(slip = Slip(now.must.first, doubt = null, shown = true, sure = true)))
        val end = if (to == ids.lastOf(ids.ayahOf(to))) to + 1 else to
        // A sure mark stays until its word is said, also when the reader goes back to come to it again.
        val slip = now.slip?.takeIf { to == at && !over || it.sure && inOrder && it.word !in from..end }
        // One that was shown already does not go away for being said again.
        val saying = if (to == at && to in kept) now.saying else if (to in kept) 0 else to
        // They joined in after the first of the words that were recited to them. The listener may take their first word for that one, and then find it left out.
        val joined = when {
            heard.upTo == 0 || to < now.must.first -> now.joined
            from in now.must.first + 1..now.must.last -> now.must.first until from
            now.must.isEmpty() && joinsIn(from) -> at until from
            now.joined.isEmpty() && !now.must.isEmpty() -> now.must.first..now.must.first
            else -> now.joined
        }
        val on = heard.copy(
            joined = joined,
            earliest = minOf(now.earliest, from), at = to, held = null, strayed = false, slip = slip, rest = null, lead = IntRange.EMPTY,
            saying = saying, sayingSince = now.sayingSince.takeIf { saying == now.saying },
            turned = maxOf(now.turned, at).takeIf { it > to && again } ?: 0,
            must = if (to < now.must.first) heard.must else IntRange.EMPTY,
            anchored = now.anchored || ids.count((if (inOrder) now.stretch else from)..to) >= HELD_FAR
        )
        if (inOrder) return with((if (apart) on.moved(from) else on).copy(read = kept + (from..end)))
        val shown = now.doubts.values.fold(kept) { shown, d -> if (d.word >= now.stretch) unopened(shown, d, from) else shown }
        val gap = if (at != 0 && from > at && ids.count(at + 1 until from) <= GAP) ids.after(at) else 0
        val noted = if (gap == 0 || !now.must.isEmpty()) now.doubts
        else {
            val tinted = now.slip?.let { it.shown && it.word == gap } == true
            now.doubts + ("gap $gap" to Doubted(if (elsewhere) ReviewKind.OTHER else ReviewKind.MISSED, gap, sure = false, own = true, tinted = tinted))
        }
        val told = if (now.must.isEmpty() && joined == now.joined) emptySet() else joined.toSet()
        val left = if (told.isEmpty()) noted else noted.filterValues { it.word !in told || it.kind != ReviewKind.MISSED && !now.half }
        return with((if (gap == 0 && !leads) on.moved(from) else on).copy(read = shown + told + (from..end), doubts = left, past = now.past + (noted.keys - left.keys), stretch = from))
    }

    /**
     * The verse they seemed to have begun was another that begins alike, now that the two part: one they had said and say again,
     * so that nothing of this one was said; or one further on, and then this one was said up to there. Null when it is not so.
     */
    private fun parted(start: Int, to: Int): ReciteTake? {
        if (at == 0 || !now.must.isEmpty()) return null
        val begun = ids.ayahOf(at)
        val other = ids.ayahOf(start)
        if (other == begun || ids.ayahOf(to) != other || !ids.isSameSurah(at, start) || start - ids.firstOf(other) > BESIDE) return null
        val first = ids.firstOf(begun)
        val shared = ids.openings.shared(begun, other).words
        // The listener may take the word at which they part for the one it expects.
        if (shared == 0 || at > first + shared || ids.lastOf(begun) in read) return null
        val again = other < begun
        val last = if (again) ids.before(first) else first + shared - 1
        if (at <= last || again && (last !in read || start !in read)) return null
        val none = now.doubts.filterValues { it.word in first..first + shared }.keys
        return with(
            now.copy(
                read = read - (last + 1..at).filter { ids.ayahOf(it) == begun }.toSet(), at = last, doubts = now.doubts - none, past = now.past + none,
                held = null, strayed = false, slip = null, saying = 0, sayingSince = null
            )
        )
    }

    /**
     * The verse before that of [word] which begins almost the same, when something else heard at [word] may be that one's opening:
     * then they say it again, and it is no mistake. 0 when there is none, or they have gone on past where the two part.
     */
    private fun maybeAgain(word: Int): Int {
        if (word == 0 || !now.must.isEmpty()) return 0
        val verse = ids.ayahOf(word)
        val first = ids.firstOf(verse)
        val come = now.place?.second?.takeIf { ids.ayahOf(it) == verse } ?: at
        if (at != ids.before(first) && ids.ayahOf(at) != verse) return 0
        return (verse - 1 downTo maxOf(1, verse - RUN_UP_VERSES)).firstOrNull { other ->
            ids.firstOf(other) in read && ids.isSameSurah(ids.firstOf(other), first) &&
                ids.openings.shared(verse, other).let { it.odd != 0 && come <= first + it.words && word - first + 1 in it.odd - BESIDE..it.odd + BESIDE }
        } ?: 0
    }

    /**
     * The word they are saying of a verse before, when they are heard to come to the word [to] of one that begins almost the
     * same, and the listener is sure that it is not quite that. Null when it is not so, or they are past where the two part.
     */
    private fun sayingAgain(to: Int): Int? {
        val verse = ids.ayahOf(to)
        val open = now.doubts.values.firstOrNull { it.open && ids.ayahOf(it.word) == verse } ?: return null
        val other = maybeAgain(open.word).takeIf { it != 0 } ?: return null
        val shared = ids.openings.shared(verse, other).words
        val word = to - ids.firstOf(verse)
        if (word > shared) return null
        return ids.firstOf(other) + (word + ids.openings.shared(other, verse).words - shared).coerceAtLeast(0)
    }

    /** So far back a reader may begin, to come to the word due: from the verse before its own, or a few words. */
    private fun runUp(): Int = minOf(ids.fromVerseBefore(due), due - RUN_UP)

    /** To come to the word due they may also begin with verses from before the first one they recited. */
    private fun isRunUp(from: Int): Boolean =
        now.stays && at != 0 && (if (now.stretch == 0) due else now.stretch).let { first ->
            from < first && ids.isSameSurah(from, first) && from >= ids.versesBefore(first, RUN_UP_VERSES)
        }

    /**
     * Whether a reader who is not followed says the words from [from] on elsewhere: [far] back, not read so far, or ahead, past more
     * words than the listener may have missed.
     */
    private fun isAway(from: Int, far: Boolean, follows: Boolean): Boolean = when {
        !now.stays -> false
        // Before enough was heard to know where they are, only those words are held to be left out that lie just ahead.
        !now.anchored -> !follows && now.must.isEmpty() && at != 0 && ids.count(now.stretch..at) >= HELD_SOON && !joinsIn(from) &&
            !ids.endsSurah(at) && from > at && ids.count(at + 1 until from) in NEAR + 1..GAP
        far -> true
        follows -> false
        // On the way back to the word due it does not matter what is not heard of those before it.
        !now.must.isEmpty() -> from !in at + 1..now.must.last
        joinsIn(from) -> false
        // After a surah's end they may go on anywhere.
        ids.endsSurah(at) -> false
        else -> from <= at || ids.count(at + 1 until from) > NEAR
    }

    /** Of the words just recited to them none, or as it seems only the first, was said before [from], which is one of them too. */
    private fun joinsIn(from: Int): Boolean = from in at + 1..now.upTo && (!now.must.isEmpty() || now.joined == at..at)

    private fun isJoined(kind: ReviewKind, word: Int): Boolean =
        !now.joined.isEmpty() && word in now.joined.first - BESIDE..now.joined.last && (now.half || kind == ReviewKind.MISSED && now.must.isEmpty())

    /** Past the word to be said again, and those just recited to the reader. */
    private fun isPast(word: Int): Boolean = !now.must.isEmpty() && word > now.must.last

    private fun isSpoilt(start: Int, to: Int): Boolean {
        val fit = now.fit ?: return false
        // The words before it, said once more, may not have been told apart: they do not fit either.
        val misfit = if (fit.first) MISFIT_FIRST else MISFIT
        return !now.half && !now.must.isEmpty() && to >= now.must.first && fit.start == start && fit.worse >= misfit &&
            start <= now.must.first && fit.words >= ids.count(start..now.must.first)
    }

    private fun fitOf(start: Int, to: Int, share: Double): Fit {
        val before = now.fit?.takeIf { it.start == start } ?: now.fitBefore?.takeIf { it.start == start }
        val words = ids.count(start..to)
        val off = share * words
        // The same words again say nothing new, unless they are heard better.
        if (before != null && before.words == words && off >= before.off) return before
        val worse = off - (before?.off ?: 0.0)
        val steady = if (worse > STEADY * maxOf(1, words - (before?.words ?: 0))) 0 else (before?.steady ?: 0) + 1
        return Fit(start, words, off, worse, steady, first = now.place == null)
    }

    private fun doubt(d: Heard.Doubt): ReciteTake {
        if (d.id in now.past) return this
        if (now.closed != 0) return with(now.copy(past = now.past + d.id))
        if (d.closing) closed(d.id)?.let { return it }
        val word = ids.of(d.at)
        // The listener begins anew at the verse gone back to, and misses there what had been said before. And on the way back to the
        // word due they may begin in the middle of a word: all of it had been said well already.
        val saidBefore = word in now.done && (d.kind == ReviewKind.MISSED || now.stays && at <= now.done.last + PASSED)
        if (isJoined(d.kind, word)) return with(now.copy(past = now.past + d.id, doubts = now.doubts - d.id))
        if (now.granted != 0 && word in now.granted - BESIDE..now.granted + BESIDE) return with(now.copy(past = now.past + d.id))
        if ((now.rest != null || saidBefore) && d.id !in now.doubts) return with(now.copy(past = now.past + d.id))
        val left = isLeftAtEnd(d, word)
        if (d.over && !left || word == 0 || word < now.earliest) {
            val slip = now.slip?.let { if (it.doubt == d.id || it.word == word) it.takenBack() else it }
            val gaps = if (d.over && d.kind == ReviewKind.MISSED && word != 0) gapsAt(word) else emptySet()
            return if (d.id in now.doubts || slip != now.slip || gaps.isNotEmpty()) {
                with(now.copy(doubts = now.doubts - d.id - gaps, slip = slip))
            } else this
        }
        val sureBefore = now.doubts[d.id]?.sure == true
        val open = (d.sure || left) && !sureBefore && maybeAgain(word) != 0
        val doubted = Doubted(d.kind, word, (d.sure || left || sureBefore) && !open, since = now.doubts[d.id]?.since.takeIf { open }, open = open)
        return with(
            now.copy(
                read = if (sureBefore) read else unopened(read, doubted, now.stretch),
                doubts = now.doubts + (d.id to doubted),
                slip = if (at != 0 && word == ids.after(at)) slipped(d.id) else now.slip
            )
        )
    }

    /**
     * The listener suspected a verse's last [word] to be left out or another, and then could not judge it. In 84 faultless
     * recitations it never suspected one that the reader had come to, so its suspicion is taken for right. Elsewhere in a
     * verse such doubts come of good recitation too.
     */
    private fun isLeftAtEnd(d: Heard.Doubt, word: Int): Boolean =
        d.unjudged && d.id in now.doubts && d.kind != ReviewKind.EXTRA && word != 0 && ids.isLast(word) && cameTo(word)

    /** The gaps seen here around [word]. The listener, who doubted it too and thought better of it, may place it a word or two aside. */
    private fun gapsAt(word: Int): Set<String> {
        val furthest = read.maxOrNull() ?: 0
        return now.doubts.filterValues { it.own && word in it.word - BESIDE..gapEnd(it.word, furthest) + BESIDE }.keys
    }

    /** The reader has ended after a verse: what the listener made of their closing words in the next one was not recited. */
    private fun closed(doubt: String): ReciteTake? {
        if (at == 0) return null
        // The last word of the verse finished: the listener may have gone on to the first words of the next one already.
        val last = if (at == ids.lastOf(ids.ayahOf(at))) at
        else generateSequence(at) { ids.before(it) }.take(OPENING).firstOrNull { ids.isFirst(it) }?.let { ids.before(it) }?.takeIf { it in read }
            // In the middle of a verse nobody closes: it is a word like others.
            ?: return null
        val next = ids.nextVerse(last)
        // That one may have been recited before.
        val kept = if (at != last && ids.after(at) !in read) read - (next.first..at).toSet() else read
        return with(
            now.copy(
                read = kept, doubts = now.doubts.filterValues { it.word !in next || it.word in kept }, at = last,
                held = null, strayed = false, fit = null, slip = null, place = null, voice = null,
                saying = 0, sayingSince = null, past = now.past + doubt, closed = last
            )
        )
    }

    /** After closing, the listener stretches the verse before over the first words of the next. To go on is to pass those, or to be elsewhere. */
    private fun goesOn(to: Int, off: Double): Boolean {
        val next = ids.nextVerse(now.closed)
        return to != now.closed && (to !in next || to - next.first >= OPENING || to == next.last && off <= CLEAR)
    }

    /** Something else is heard than the word due. After a surah's last word nothing is due: there the reader may say what they like. */
    private fun slipped(doubt: String? = null): Slip? {
        val before = now.slip
        if (at == 0 || ids.endsSurah(at)) return null
        // They began unheard: until they are found again it is not known what they say.
        if (now.half && !now.must.isEmpty()) return null
        if (before?.word != ids.after(at)) return Slip(ids.after(at), doubt)
        if (before.calmed) return before.copy(doubt = doubt, calmed = false, short = false)
        return if (doubt == null && before.doubt != null) before.copy(doubt = null) else before
    }

    /**
     * A verse's last word that fitted a little less waits for the words after it. When the voice stops there none will come: it
     * was read.
     */
    private fun settled(): ReciteTake {
        val place = now.waits ?: return this
        return if (ids.isLast(ids.of(place.to))) with(now.copy(waits = null)).reach(place, settled = true) else this
    }

    /** The word being said has ended once the voice stops, or when it has been too long for one word: a room can be loud. */
    private fun finished(time: Heard.Time): ReciteTake {
        val since = now.sayingSince
        return when {
            saying == 0 -> this
            time.quietMs >= PAUSE_MS || since != null && time.ms - since >= LONGEST_MS -> finished()
            since == null -> with(now.copy(sayingSince = time.ms))
            else -> this
        }
    }

    private fun rested(time: Heard.Time): ReciteTake {
        val rest = now.rest ?: return this
        val quiet = time.quietMs >= PAUSE_MS
        return when {
            rest.since == null -> with(now.copy(rest = Rest(time.ms, quiet)))
            rest.quiet && !quiet || time.ms - rest.since >= LONGEST_MS -> with(now.copy(rest = null))
            quiet && !rest.quiet -> with(now.copy(rest = rest.copy(quiet = true)))
            else -> this
        }
    }

    /** The same take for as long as nothing shows, since this comes with every piece of sound. */
    private fun passed(time: Heard.Time): ReciteTake {
        if (at == 0 || now.rest != null || now.closed != 0) return this
        val slip = now.slip
        // Who is not followed tries again after a pause: the word may go wrong again.
        if (slip?.sure == true) return if (now.stays && time.quietMs >= PAUSE_MS) with(now.copy(slip = null, place = null, voice = null)) else this
        val voice = now.voice
        if (voice == null || slip != null && slip.since == null && !slip.calmed) {
            val since = slip?.since ?: time.ms.takeUnless { slip?.calmed == true }
            return with(now.copy(voice = voice ?: time.voicedMs, slip = slip?.copy(since = since)))
        }
        val stood = slip?.since?.let { time.ms - it } ?: 0
        val stuck = time.voicedMs - voice >= STUCK_MS
        val wait = if (slip?.doubt != null && maybeAgain(slip.word) != 0) ALIKE_MS else if (ids.isFirst(ids.after(at))) SLIP_VERSE_MS else SLIP_MS
        val due = (if (stood >= wait || stuck) slipped() else null) ?: return this
        // Who has gone back to come to the word again is not found at once, and until then it is not known what they say:
        // unless they are heard at that word, or the listener itself has its doubt about it.
        val unfound = !now.must.isEmpty() && here == 0 && slip?.doubt == null && now.place?.first != now.must.first
        val sure = stood >= maxOf(wait, if (unfound) UNFOUND_MS else SURE_MS) || stuck
        if (due.shown && !sure) return this
        return with(now.copy(slip = due.copy(shown = true, sure = sure), saying = 0, sayingSince = null))
    }

    /**
     * A gap seen here counts once the listener has had the time to say that there is none. And what it is sure of, but may only
     * be another verse said again, once they have gone on past that, or it has had the time to show.
     */
    private fun stood(time: Heard.Time): ReciteTake {
        val new = now.doubts.filterValues { it.own && !it.stood || it.open }
        val changed = new.mapNotNull { (id, d) ->
            when {
                d.open && maybeAgain(d.word) == 0 -> id to d.copy(sure = true, open = false)
                d.since == null -> id to d.copy(since = time.ms)
                d.open -> if (time.ms - d.since >= ALIKE_MS) id to d.copy(sure = true, open = false) else null
                else -> if (time.ms - d.since >= GAP_MS) id to d.copy(stood = true) else null
            }
        }
        return if (changed.isEmpty()) this else with(now.copy(doubts = now.doubts + changed))
    }

    /** Silent with one word of the verse left, the reader takes it for finished, or said the last word unheard. */
    private fun stopped(time: Heard.Time): ReciteTake =
        if (time.quietMs < SHORT_MS || now.slip != null) this else short()?.let { with(now.copy(slip = it)) } ?: this

    /**
     * The mark on a verse's last word when it alone is left. It is tinted, and nobody is told: they may be thinking. Not where
     * the reader has yet to go on from the words shown, or from the place gone back to.
     */
    private fun short(): Slip? {
        val due = if (at == 0 || at in now.done || now.closed != 0) 0 else ids.after(at)
        return if (due == 0 || !ids.isLast(due) || ids.isFirst(due) || due in prompted || due in read) null
        else Slip(due, doubt = null, shown = true, calmed = true, short = true)
    }

    /** Silent for long within a verse, the reader is looking for the word due. */
    private fun waited(time: Heard.Time): ReciteTake {
        if (time.quietMs < LOST_MS || at == 0 || now.closed != 0) return this
        val due = ids.after(at)
        return if (ids.isFirst(due) || due in now.waited) this else with(now.copy(waited = now.waited + due))
    }

    /** A verse begins and is broken off for another, at [next]: its opening sounds had counted as read. */
    private fun unopened(read: Set<Int>, d: Doubted, next: Int): Set<Int> =
        if ((d.sure || d.own) && d.kind == ReviewKind.MISSED && d.word < next && cameTo(d.word)) read - (d.word until next) else read

    /**
     * Whether the reader came to [word]: it was recited, or one a little before it. The listener compares with a whole surah,
     * and of one who went on in its middle it may say that they left out or changed words near its beginning.
     */
    private fun cameTo(word: Int): Boolean =
        word in read || generateSequence(ids.before(word)) { ids.before(it) }.take(GAP + 1).any { it in read }

    /** The last word of the gap that begins at [word]: up to where the reader went on, or [word] alone until they have. */
    private fun gapEnd(word: Int, furthest: Int): Int =
        (word + 1..furthest).firstOrNull { it in read }?.let { maxOf(word, ids.before(it)) } ?: word

    private fun with(now: Now) = ReciteTake(ids, now)

    private companion object {
        /** A gap of so many words is a slip in reading on, not another place. */
        const val NEAR = 2
        /** Going on more words ahead than this is taken for a choice to recite elsewhere, not for words forgotten. */
        const val GAP = 20
        /** Nor are so many forgotten when the listener says so: it is about a page of the Mushaf. */
        const val LEAP = 130
        /** How many words in a row show that the reader really goes on there: after such a gap, elsewhere, and elsewhere when heard badly. */
        const val HELD_NEAR = 2
        const val HELD_SOON = 3
        const val HELD_FAR = 5
        const val HELD_UNCLEAR = 8
        /** So many words may have been said unheard, while others were still being recited to the reader. */
        const val UNHEARD = 6
        const val SAID_OVER = 4
        /** So many words back is no other place, but a start to come to the word due. */
        const val RUN_UP = 12
        const val RUN_UP_VERSES = 3
        /** Up to so many words after a slip the reader goes back to it by themselves. */
        const val PASSED = 12
        /** Up to this share of the sounds off, a place is heard clearly; up to this much of a word off, a word fits. */
        const val CLEAR = 0.12
        const val STEADY = 0.15
        /** So much of a word off at once is something else than the word due. */
        const val MISFIT = 0.5
        const val MISFIT_FIRST = 1.0
        /**
         * How long something else is heard before the word due is marked: the listener often thinks better of it. Longer where
         * a verse begins, since the reader may be on the way to another surah.
         */
        const val SLIP_MS = 700L
        const val SLIP_VERSE_MS = 3_000L
        /** And longer where the verse begins almost like another: from there to where 67:16 and 17 part a slow reciter needs 5.4 seconds. */
        const val ALIKE_MS = 8_000L
        /** How long it must stand to be told and kept. A gap waits longer, for the listener to think better of its own doubt there. */
        const val SURE_MS = 2_000L
        const val UNFOUND_MS = 4_000L
        const val GAP_MS = 2_500L
        /** In 77 minutes of good recitation nobody was silent within a verse for more than 5.7 seconds. */
        const val LOST_MS = 6_000L
        /**
         * Silence one word before a verse's end. In 77 minutes of good recitation only once did a reader pause there for as
         * long.
         */
        const val SHORT_MS = 2_000L
        /** So far from a gap the listener's word is still about it. */
        const val BESIDE = 2
        /** So much voice without a new place is something else too. Slow reciters stay on one word for 3 seconds. */
        const val STUCK_MS = 5_000L
        /** Silence that ends a word. Shorter ones come within a word too, at a letter that stops the breath. */
        const val PAUSE_MS = 500L
        /** The longest word measured, by a slow reciter, went on for 5.1 seconds after it was named. */
        const val LONGEST_MS = 6_000L
        /** So many of a verse's first words can be heard in what is no part of it. */
        const val OPENING = 3
    }
}
