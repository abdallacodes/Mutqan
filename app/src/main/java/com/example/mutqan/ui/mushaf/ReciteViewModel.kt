package com.example.mutqan.ui.mushaf

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.mutqan.domain.MistakeTag
import com.example.mutqan.domain.RecallOutcome
import com.example.mutqan.domain.recite.Certainty
import com.example.mutqan.domain.recite.Heard
import com.example.mutqan.domain.recite.Hearing
import com.example.mutqan.domain.recite.HearingWatch
import com.example.mutqan.domain.recite.ReciteBuzz
import com.example.mutqan.domain.recite.ReciteEngine
import com.example.mutqan.domain.recite.ReciteFiles
import com.example.mutqan.domain.recite.ReciteKnock
import com.example.mutqan.domain.recite.Mistake
import com.example.mutqan.domain.recite.NotedPlace
import com.example.mutqan.domain.recite.RecitationsRepository
import com.example.mutqan.domain.recite.ReciteLog
import com.example.mutqan.domain.recite.ReciteOutcome
import com.example.mutqan.domain.recite.RecitePart
import com.example.mutqan.domain.recite.ReciteSound
import com.example.mutqan.domain.recite.ReciteTake
import com.example.mutqan.domain.recite.ReviewItem
import com.example.mutqan.domain.recite.ReviewKind
import com.example.mutqan.domain.recite.VoiceMeter
import com.example.mutqan.domain.recite.WordAt
import com.example.mutqan.domain.recite.WordIds
import com.example.mutqan.quran.QuranAyah
import com.example.mutqan.quran.QuranRepository
import dev.tilawa.Passage
import dev.tilawa.SessionPolicy
import dev.tilawa.TilawaEvent
import dev.tilawa.TilawaSession
import dev.tilawa.WordRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** While [STARTING] the microphone is open already, and the listener not there yet. [BETWEEN] two places of a [Round] it is closed. */
enum class RecitePhase { OFF, STARTING, LISTENING, ENDING, BETWEEN }

/** What the reader came to the page to recite; it begins when they arrive. */
sealed interface ToRecite {
    /** A portion of the day, by its [verses]. */
    data class Portion(val verses: IntRange) : ToRecite
    /** The mistakes known so far. */
    data object Mistakes : ToRecite
}

/**
 * The mistakes known so far, recited one after the other: the one now is number [at] of [of]. Once it is over, whether it was
 * [right]; null when nothing was said.
 */
data class Round(val at: Int, val of: Int, val right: Boolean? = null)

/** Why listening stopped by itself. */
enum class ReciteStop { QUIET, FAILED }

/** Where the reader was when their voice went on elsewhere, and which two verses they may have [mixUps] of, the likeliest first. */
data class Left(val place: Place, val mixUps: List<Pair<Int, Int>>)

/** What became of a place since the recitation ended: the reader says that it was a slip, or read right, or has recited it again without one. */
enum class Verdict { SLIP, RIGHT, RECITED }

/**
 * A place in the list at the end. [tried]: it was recited again, and was not right yet. [heard]: a word of the Quran that
 * what was heard there is like, 0 when none is known.
 */
data class EndPlace(val noted: NotedPlace, val verdict: Verdict? = null, val tried: Boolean = false, val heard: Int = 0) {
    val item: ReviewItem get() = noted.item
    /** Only the app saw it, so the reader is asked. Who came back and said it had passed over it indeed. */
    val isUnsure: Boolean get() = !item.sure && !noted.putRight
    val isOpen: Boolean get() = verdict == null || verdict == Verdict.SLIP
}

/** A recitation that has ended. [pages]: those at least half recited; [helped]: not all from memory. */
data class ReciteEnd(
    val take: ReciteTake,
    val places: List<EndPlace>,
    val pages: List<Int>,
    val helped: Boolean,
    /** Its pages have been logged as revised. */
    val logged: Boolean = false,
    /** It was a [Round]: its places are mistakes of earlier recitations. */
    val isRound: Boolean = false
) {
    private val counted = places.map { it to it.item.kind }.filter { (it, _) -> it.verdict != Verdict.RIGHT && (!it.isUnsure || it.verdict != null) }.map { it.second }
    val outcome: RecallOutcome get() = ReciteOutcome.suggested(counted.count { it.isSlip }, helped, pages.size)
    val tags: Set<MistakeTag> get() = ReciteOutcome.tags(counted)
    val openPlaces: Int get() = places.count { it.isOpen }
    val recitedPlaces: Int get() = places.count { it.verdict == Verdict.RECITED }

    fun with(place: EndPlace): ReciteEnd = copy(places = places.map { if (it.noted == place.noted) place else it })
}

/** How to listen. [covered]: no word is shown as it is said. [buzz], [knock]: how the phone tells of a place to look at again. */
data class Manner(val covered: Boolean, val buzz: Boolean, val knock: Boolean)

data class ReciteUiState(
    val phase: RecitePhase = RecitePhase.OFF,
    /** What has been heard; it stays on the page after the recitation, until it is covered again. */
    val take: ReciteTake? = null,
    /** The page stays covered: it shows the place reached and what to look at again, and no word. */
    val covered: Boolean = false,
    /** The Mushaf page of the word reached, 0 before any. */
    val page: Int = 0,
    /** Until a word is heard: the surahs on the page when there are several, for the reader to say which is coming, and the one [expected]. */
    val surahs: List<Int> = emptyList(),
    val expected: Int = 0,
    /** Where the reader was when their voice took the page to one that does not follow; null when they went on in order. */
    val left: Left? = null,
    /** The latest thing to look at again, told as the recitation goes on. */
    val latest: ReviewItem? = null,
    /** While it listens: whether the reader is heard, and followed. */
    val hearing: Hearing = Hearing.FINE,
    /** A passage recited on its own; null while the reader goes on for as long as they like. */
    val part: RecitePart? = null,
    /** The verse [part] begins with, when no words before it are shown to go on from; 0 otherwise. */
    val from: Int = 0,
    /** While the mistakes known so far are recited. */
    val round: Round? = null,
    /** How the recitation went, once it has ended; it stays while one of its places is recited again. */
    val end: ReciteEnd? = null,
    /** [end] is to be shown now. */
    val ended: Boolean = false,
    val stopped: ReciteStop? = null
) {
    val listening: Boolean get() = phase != RecitePhase.OFF

    /** A word has been heard; of a passage, one after those that were shown. */
    val begun: Boolean get() = take != null && take.at > (part?.cue?.last ?: 0)

    /** The word to mark as the place reached; until [part] is begun, its first. */
    val hereWord: Int
        get() = when {
            !listening || phase == RecitePhase.BETWEEN -> 0
            from != 0 && !begun -> part?.from ?: 0
            covered -> take?.at ?: 0
            else -> take?.saying ?: 0
        }

    /**
     * The words shown: those heard, unless the page stays [covered], those the reader is to go on from, and those they asked for.
     * At the end also those that were read right after all, and between two places of a round those of the one just recited.
     */
    val shownWords: Set<Int> by lazy {
        val over = part?.takeIf { phase == RecitePhase.BETWEEN }?.let { it.from..it.to } ?: IntRange.EMPTY
        val given = take?.prompted.orEmpty() + (part?.cue ?: IntRange.EMPTY) + over
        val right = if (listening) emptySet() else wordsOf(end?.places.orEmpty().filter { !it.isOpen })
        if (covered) given else take?.shown.orEmpty() + given + right
    }

    /** The words the reader asked for; at the end, those they have not recited by themselves since. */
    val promptedWords: Set<Int> by lazy {
        if (listening || end == null) take?.prompted.orEmpty()
        else wordsOf(end.places.filter { it.item.kind == ReviewKind.PROMPTED && it.isOpen })
    }

    /** The words to mark on the page, and those of them that are not sure. What the reader has settled since is marked no more. */
    val reviewWords: Set<Int> by lazy { if (listening || end == null) take?.reviewWords.orEmpty() else wordsOf(end.places.filter { it.item.kind.isSlip && it.isOpen && !it.noted.putRight }) }
    val unsureWords: Set<Int> by lazy {
        if (listening || end == null) take?.unsureWords.orEmpty() else wordsOf(end.places.filter { it.isUnsure && it.verdict == null })
    }

    private fun wordsOf(places: List<EndPlace>): Set<Int> = places.flatMapTo(HashSet()) { it.item.firstWordId..it.item.lastWordId }
}

/**
 * Listens to a recitation from memory on the covered page: which words were said, and which to look at again. One listening
 * goes on to the end of the surah and then into the next. The sound is used as it comes and never kept; what is kept is
 * which verses were recited and the places marked (see [RecitationsRepository]).
 */
class ReciteViewModel(app: Application) : AndroidViewModel(app) {
    private val quran = QuranRepository.getInstance(app)
    private val recitations = RecitationsRepository.create(app)
    private val _state = MutableStateFlow(ReciteUiState())
    val state = _state.asStateFlow()
    private val _level = MutableStateFlow(0f)
    /** How loud the reader is, 0 to 1, ten times a second. Apart from [state], so that the page is not drawn again with it. */
    val level = _level.asStateFlow()
    private var job: Job? = null
    private var listening: Listening? = null
    @Volatile private var on = false
    /** When the latest thing to look at again was told. */
    private var toldAt = 0L
    @Volatile private var manner = Manner(covered = false, buzz = false, knock = false)
    /** The recitation of [ReciteUiState.end] as it was kept; null when it was too short for that. */
    private var kept: RecitationsRepository.Kept? = null
    /** The mistakes of the latest [Round], by their first word. */
    private var known: Map<Int, Mistake> = emptyMap()
    /** Whether a [Round] goes on to its next place, and at once. */
    @Volatile private var goesOn = false
    @Volatile private var hurry = false
    /** Counts the recitations, so that one cancelled does not end the next. */
    @Volatile private var run = 0
    /** The page the reader asked to go back to, until the listening has done so. */
    @Volatile private var backTo = 0
    /** The surah the reader said is coming, likewise; and that they asked for the next word. */
    @Volatile private var chosen = 0
    @Volatile private var asked = false

    /**
     * One recitation while it goes on, from the verse [first] or the [part] asked for: [startedAt] by the clock, the rest
     * since the phone started. [begins]: the first verse on the page of each surah that is on it.
     */
    private class Listening(
        val ids: WordIds,
        val startPage: Int,
        val first: QuranAyah,
        val begins: Map<Int, Int> = emptyMap(),
        val part: RecitePart? = null
    ) {
        val cue = part?.cue ?: IntRange.EMPTY
        val log = ReciteLog(ids, cue)
        var take = ReciteTake(ids, cue)
        /** The last word said on each page. */
        val lastOn = HashMap<Int, Int>()
        val startedAt = System.currentTimeMillis()
        val began = SystemClock.elapsedRealtime()
        var lastWordAt = began
    }

    /**
     * Listens from the first of the [pages] in view on, for as long as the reader goes on. Where those have verses of
     * [portion], a portion of the day, it begins with the first of these, and ends by itself after the portion's last.
     */
    fun start(pages: List<Int>, manner: Manner, portion: IntRange? = null) = begin(
        manner,
        ReciteUiState(covered = manner.covered),
        what = { ids ->
            val verses = pages.flatMap { quran.ayahsOnPage(it) }
            val due = verses.firstOrNull { portion != null && it.id in portion }
            if (portion != null && due != null) {
                val part = RecitePart.of(due.id..portion.last, ids)
                _state.update { it.copy(part = part, from = due.id) }
                Listening(ids, pages.first(), due, part = part)
            } else verses.firstOrNull()?.let { first ->
                val begins = verses.groupBy({ it.surah }, { it.ayah }).mapValues { it.value.min() }
                if (begins.size > 1) _state.update { it.copy(surahs = begins.keys.toList(), expected = first.surah) }
                Listening(ids, pages.first(), first, begins)
            }
        },
        keep = { heard ->
            recitations.keep(heard.log, heard.startedAt, heard.lastWordAt - heard.began) to endOf(heard)
        },
        then = { (kept, end) ->
            this@ReciteViewModel.kept = kept
            known = emptyMap()
            copy(take = end.take, part = null, from = 0, end = end.takeIf { it.take.wordsRead > 0 }, ended = end.take.wordsRead > 0)
        }
    )

    /** Listens to one place of the recitation that has ended once more, from a few words before it; then its end shows again. */
    fun again(place: EndPlace, manner: Manner) {
        val end = _state.value.end ?: return
        begin(
            manner,
            ReciteUiState(covered = manner.covered, end = end),
            what = { ids -> toPlaces(listOf(place), ids) },
            keep = { heard -> recited(listOf(place), heard) },
            then = { now -> copy(take = end.take, part = null, from = 0, left = null, end = now.fold(end, ReciteEnd::with), ended = true) }
        )
    }

    /** Listens to the mistakes known so far, one place after the other, in the order of the Mushaf; then shows how they went. */
    fun startMistakes(manner: Manner) {
        if (job?.isActive == true) return
        this.manner = manner
        val mine = ++run
        goesOn = true
        val shown = ReciteUiState(covered = manner.covered)
        _state.value = shown.copy(phase = RecitePhase.STARTING)
        job = viewModelScope.launch {
            val (ids, open) = withContext(Dispatchers.IO) {
                val ids = wordIds(quran)
                // Version 7.5.0 could keep all between two verses alike as left out, half a surah long. That is no place to recite.
                ids to recitations.openMistakes().filter { ids.count(it.firstWordId..it.lastWordId) <= LONGEST_PLACE }
            }
            kept = null
            known = open.associateBy { it.firstWordId }
            var end = ReciteEnd(ReciteTake(ids), open.map { EndPlace(NotedPlace(it.item, putRight = false)) }, emptyList(), helped = false, isRound = true)
            val rounds = RecitePart.rounds(open.map { it.item }, ids)
            var stopped: ReciteStop? = null
            for ((i, items) in rounds.withIndex()) {
                val places = end.places.filter { it.item in items }
                val round = Round(i + 1, rounds.size)
                val (now, why) = once(mine, shown.copy(end = end, round = round), { toPlaces(places, it) }, { recited(places, it) })
                if (mine != run) return@launch
                stopped = why
                if (now != null) end = now.fold(end, ReciteEnd::with)
                val right = now?.takeIf { it != places }?.all { it.verdict == Verdict.RECITED }
                _state.update { it.over(why).copy(phase = RecitePhase.BETWEEN, end = end, round = round.copy(right = right)) }
                // How it went, and the words of the place, are seen for a moment before the page turns to the next.
                val until = SystemClock.elapsedRealtime() + if (right == null) 0 else if (right) RIGHT_MS else NOT_YET_MS
                while (goesOn && !hurry && SystemClock.elapsedRealtime() < until) delay(50)
                if (!goesOn || stopped != null) break
            }
            _state.value = shown.copy(take = end.take, end = end, ended = end.places.isNotEmpty(), stopped = stopped)
        }
    }

    /** What is to be listened to for [places] to be recited once more; the page shows the words to go on from. */
    private suspend fun toPlaces(places: List<EndPlace>, ids: WordIds): Listening? {
        val part = RecitePart.around(places.map { it.item }, ids)
        // A page with the words to go on from: the place itself may begin the next one.
        val seen = quran.wordsByIds(listOf(if (part.cue.isEmpty()) part.from else part.cue.last)).firstOrNull() ?: return null
        val first = quran.ayahById(ids.ayahOf(if (part.cue.isEmpty()) part.from else part.cue.first)) ?: return null
        return Listening(ids, seen.page, first, part = part).also { new ->
            _state.update { it.copy(part = part, from = if (part.cue.isEmpty()) first.id else 0, page = seen.page, take = new.take) }
        }
    }

    /** What became of [places], recited once more in [heard]. */
    private suspend fun recited(places: List<EndPlace>, heard: Listening): List<EndPlace> {
        recitations.keepAgain(heard.log, heard.startedAt)
        return places.mapIndexed { i, place ->
            when {
                heard.log.isRight(place.item) -> place.copy(verdict = Verdict.RECITED, tried = false)
                // Who stopped before the second of them has not tried it.
                heard.log.words > 0 && (i == 0 || heard.take.at >= place.item.firstWordId) -> place.copy(tried = true)
                else -> place
            }
        }
    }

    /** The reader says of a place in the list at the end that it was a [slip], or not; null takes that back. */
    fun settle(place: EndPlace, slip: Boolean?) {
        val verdict = slip?.let { if (it) Verdict.SLIP else Verdict.RIGHT }
        _state.update { it.copy(end = it.end?.with(place.copy(verdict = verdict))) }
        known[place.item.firstWordId]?.let { mistake ->
            // One of earlier recitations: it goes out of the history, or back in.
            viewModelScope.launch { if (slip == false) recitations.remove(mistake) else recitations.putBack(mistake) }
            return
        }
        val of = kept ?: return
        // What was kept from the start is so again; what was not is as if it had never been noted.
        val isKept = place.item.certainty != Certainty.PASSING
        viewModelScope.launch { recitations.settle(of, place.noted, slip ?: if (isKept) true else null) }
    }

    /** The verses that [place], from a recitation listened to, lies in. */
    fun versesOf(place: ReviewItem): IntRange = cachedIds?.let { it.ayahOf(place.firstWordId)..it.ayahOf(place.lastWordId) } ?: IntRange.EMPTY

    /** The pages of the recitation that has ended were logged as revised. */
    fun logged() = _state.update { it.copy(end = it.end?.copy(logged = true)) }

    /**
     * Listens in the way of [manner] to [what] is asked for (null when it is not there). When it has ended [keep] keeps it, and
     * [then] shows what came of it; the first two are not on the main thread. [shown]: what shows from the start.
     */
    private fun <T : Any> begin(
        manner: Manner,
        shown: ReciteUiState,
        what: suspend (WordIds) -> Listening?,
        keep: suspend (Listening) -> T,
        then: ReciteUiState.(T) -> ReciteUiState
    ) {
        if (job?.isActive == true) return
        this.manner = manner
        val mine = ++run
        job = viewModelScope.launch {
            val (kept, stopped) = once(mine, shown, what, keep)
            if (mine == run) _state.update { state -> state.over(stopped).let { if (kept == null) it else it.then(kept) } }
        }
    }

    /** The state once the listening is over, [stopped] by itself or not. */
    private fun ReciteUiState.over(stopped: ReciteStop?) =
        copy(phase = RecitePhase.OFF, latest = null, hearing = Hearing.FINE, stopped = stopped)

    /** Listens once, as [begin] has it. Returns what was kept, null when it could not be, and why it stopped by itself. */
    private suspend fun <T : Any> once(
        mine: Int,
        shown: ReciteUiState,
        what: suspend (WordIds) -> Listening?,
        keep: suspend (Listening) -> T
    ): Pair<T?, ReciteStop?> {
        on = true
        hurry = false
        backTo = 0
        chosen = 0
        asked = false
        if (manner.knock) ReciteKnock.load(getApplication())
        _level.value = 0f
        _state.value = shown.copy(phase = RecitePhase.STARTING)
        var stopped: ReciteStop? = null
        var heard: Listening? = null
        var kept: T? = null
        try {
            // A scope of its own, so a microphone that fails is an error to show, not a crash.
            coroutineScope {
                val sound = microphone(mine)
                val of = withContext(Dispatchers.IO) { what(wordIds(quran)) }
                heard = of
                listening = of
                if (of != null) stopped = listen(of, sound) else on = false
            }
        } catch (e: Exception) {
            if (!currentCoroutineContext().isActive) throw e
            Log.w(TAG, "listening failed", e)
            stopped = ReciteStop.FAILED
        } finally {
            // Also when the page was left, or covered again, before it was stopped.
            kept = heard?.let { withContext(NonCancellable) { kept(it, keep) } }
            if (mine == run) {
                on = false
                listening = null
                _level.value = 0f
            }
        }
        return kept to stopped
    }

    /** What [keep] says; nothing when it could not be kept, which must not leave the page listening for ever. */
    private suspend fun <T : Any> kept(heard: Listening, keep: suspend (Listening) -> T): T? =
        try {
            withContext(Dispatchers.IO) { keep(heard) }
        } catch (e: Exception) {
            Log.w(TAG, "could not be kept", e)
            null
        }

    private fun endOf(heard: Listening): ReciteEnd {
        val places = heard.log.places()
        // Tinted only for the last moments: not kept, but the reader is asked.
        val passing = heard.take.ended().review.filter { r -> r.certainty == Certainty.PASSING && places.none { it.item.touches(r) } }
        val said = heard.log::saidFromMemory
        val all = (places + passing.map { NotedPlace(it, putRight = false) }).sortedBy { it.item.firstWordId }
        val words = wordsHeard(all.map { it.item }, heard)
        // Of a portion only its own words count: a surah may begin in the middle of its first page.
        val asked = heard.part?.let { it.from..it.to } ?: 0..Int.MAX_VALUE
        return ReciteEnd(
            take = heard.take.ended(),
            places = all.map { EndPlace(it, heard = words[it.item] ?: 0) },
            pages = heard.lastOn.keys.filter { page -> ReciteOutcome.isRecited(quran.page(page).lines.flatMap { it.wordIds }.filter { it in asked }, said) }.sorted(),
            helped = heard.log.isHelped
        )
    }

    /** The words of the Quran that were heard at [items], where that is clear enough to say. */
    private fun wordsHeard(items: List<ReviewItem>, heard: Listening): Map<ReviewItem, Int> {
        val sounds = items.mapNotNull { item -> heard.log.soundsAt(item)?.let { item to it } }
        if (sounds.isEmpty()) return emptyMap()
        val words = ReciteFiles.words(getApplication(), heard.ids)
        return sounds.associate { (item, got) -> item to got.wordIn(words, item.firstWordId) }
    }

    /** The user uncovered a verse to look at it while reciting. */
    fun shownByHand(ayahId: Int) { listening?.log?.shownByHand(ayahId) }

    /** The reader is on [page] again, by their own choice: listening goes on from the last word said there, or from its top. */
    fun goBack(page: Int) { if (_state.value.listening) backTo = page }

    /**
     * The reader says that [surah], one of those on the page, is coming. The listener is given the page from its top, and finds
     * the reader anywhere on it, but where it expects them it does so sooner.
     */
    fun expect(surah: Int) {
        if (!_state.value.listening || _state.value.begun) return
        chosen = surah
        _state.update { it.copy(expected = surah) }
    }

    /** The reader is stuck, and asks for the next word. */
    fun prompt() { if (_state.value.phase == RecitePhase.LISTENING) asked = true }

    /** Ends the recitation; what was still in doubt is decided first, and what was said while the listener was loading. */
    fun stop() {
        goesOn = false
        on = false
        _state.update { if (it.listening) it.copy(phase = RecitePhase.ENDING) else it }
    }

    /** Goes on to the next place of a [Round], without waiting for this one to be recited. */
    fun next() {
        if (_state.value.round == null) return
        hurry = true
        on = false
        _state.update { if (it.phase == RecitePhase.LISTENING || it.phase == RecitePhase.STARTING) it.copy(phase = RecitePhase.ENDING) else it }
    }

    /** The user has seen how it went, or asks to see it again. */
    fun showEnd(show: Boolean) = _state.update { it.copy(ended = show) }

    /** The user has been told why it stopped. */
    fun toldWhy() = _state.update { it.copy(stopped = null) }

    /** The page is covered again, or shown: nothing of the recitation stays on it, and one going on is dropped. */
    fun forget() {
        run++
        goesOn = false
        on = false
        job?.cancel()
        job = null
        _state.value = ReciteUiState()
    }

    override fun onCleared() {
        on = false
        ReciteKnock.release()
    }

    /**
     * Opens the microphone. That comes first: loading the listener can take seconds, the reader does not wait for it, and what
     * they say is kept for it until it is there. The sign of the voice moves from the start, so they see that they are heard.
     */
    private fun CoroutineScope.microphone(mine: Int): Channel<FloatArray> {
        val sound = Channel<FloatArray>(Channel.UNLIMITED)
        launch(Dispatchers.IO) {
            val voice = VoiceMeter()
            try {
                ReciteSound.listen({ on && mine == run && isActive }) {
                    voice.hear(it)
                    _level.value = voice.level
                    sound.trySend(it)
                }
            } finally {
                sound.close()
            }
        }
        return sound
    }

    private suspend fun listen(of: Listening, sound: Channel<FloatArray>): ReciteStop? {
        val ids = of.ids
        var take = of.take
        var part = 0
        var session = session(of.first.surah, of.first.ayah)
        var stopped: ReciteStop? = null
        try {
            _state.update { it.copy(phase = if (it.phase == RecitePhase.STARTING) RecitePhase.LISTENING else it.phase, take = take) }
            // First what was said while it was loading.
            val early = ArrayDeque(VoiceMeter.fromVoice(generateSequence { sound.tryReceive().getOrNull() }.toList()))
            val recent = ArrayDeque<FloatArray>()
            val voice = VoiceMeter()
            val watch = HearingWatch()
            suspend fun changeTo(next: TilawaSession) {
                session.dispose()
                session = next
                part++
            }
            /** To a listening just begun: no word of the last moments is lost. */
            suspend fun hearAgain() {
                for (piece in recent) {
                    take = heard(of, take, session.pushAudio(piece, ReciteSound.RATE).mapNotNull { heardOf(it, part) })
                }
            }
            of.lastWordAt = SystemClock.elapsedRealtime()
            while (true) {
                val pcm = early.removeFirstOrNull() ?: sound.receiveCatching().getOrNull() ?: break
                val surah = chosen
                if (surah != 0) {
                    chosen = 0
                    if (take.at == 0) {
                        changeTo(session(surah, of.begins[surah] ?: 1))
                        hearAgain()
                    }
                }
                val back = backTo
                if (back != 0) {
                    backTo = 0
                    val word = of.lastOn[back] ?: 0
                    val verse = withContext(Dispatchers.IO) {
                        if (word != 0) quran.ayahById(ids.ayahOf(word)) else quran.ayahsOnPage(back).firstOrNull()
                    }
                    if (verse != null) {
                        // A listening of its own again. The last moments were of the other place, so it is not given them.
                        changeTo(session(verse.surah, verse.ayah))
                        recent.clear()
                        take = take.backAt(word)
                        of.take = take
                        of.log.follow(take)
                        of.lastWordAt = SystemClock.elapsedRealtime()
                        _state.update { it.copy(take = take, page = back, left = null, latest = null) }
                    }
                }
                if (asked) {
                    asked = false
                    take = prompted(of, take)
                }
                recent.addLast(pcm)
                if (recent.size > KEPT_PIECES) recent.removeFirst()
                val before = take.at
                val time = voice.hear(pcm)
                take = heard(of, take, session.pushAudio(pcm, ReciteSound.RATE).mapNotNull { heardOf(it, part) } + time)
                // Into another surah: a listening of its own, given the last moments so its first words are not lost.
                val here = if (take.at == 0) 0 else quran.ayahIndex.surahOf(ids.ayahOf(take.at))
                if (here != 0 && here != session.passage?.surah) {
                    // From the verse the reader went on in: told of the whole surah, it takes those before for left out.
                    val went = ids.ayahOf(take.went)
                    val from = if (take.went <= take.at && quran.ayahIndex.surahOf(went) == here) quran.ayahIndex.ayahOf(went) else 1
                    val next = session(here, from)
                    take = heard(of, take, session.end().mapNotNull { heardOf(it, part) })
                    changeTo(next)
                    hearAgain()
                }
                val hearing = if (take.closed) Hearing.FINE else watch.hear(time.ms, voice.spokenMs, take.at)
                if (hearing != _state.value.hearing) _state.update { it.copy(hearing = hearing) }
                if (of.part?.isOver(take, ids, time.quietMs) == true) {
                    on = false
                    break
                }
                if (take.at != before) of.lastWordAt = SystemClock.elapsedRealtime()
                else if (on && SystemClock.elapsedRealtime() - of.lastWordAt > QUIET_MS) {
                    stopped = ReciteStop.QUIET
                    on = false
                }
            }
            heard(of, take, session.end().mapNotNull { heardOf(it, part) })
        } finally {
            withContext(NonCancellable) { session.dispose() }
        }
        return stopped
    }

    /** Shows the next word, which may be the first of the next page. Before any is heard it is the one expected. */
    private suspend fun prompted(of: Listening, before: ReciteTake): ReciteTake {
        val surah = _state.value.expected
        val first = of.part?.from
            ?: of.ids.of(if (surah in of.begins) WordAt(surah, of.begins.getValue(surah), 1) else WordAt(of.first.surah, of.first.ayah, 1))
        val take = before.prompt(first)
        if (take === before) return before
        of.take = take
        of.log.follow(take)
        of.lastWordAt = SystemClock.elapsedRealtime()
        val page = withContext(Dispatchers.IO) { quran.wordsByIds(listOf(take.prompted.last())).firstOrNull()?.page }
        _state.update { it.copy(take = take, page = page ?: it.page, latest = null) }
        return take
    }

    private suspend fun session(surah: Int, fromAyah: Int): TilawaSession {
        val last = withContext(Dispatchers.IO) { quran.surah(surah)?.versesCount } ?: fromAyah
        return ReciteEngine.start(getApplication(), Passage(surah, fromAyah, last), POLICY)
    }

    private suspend fun heard(of: Listening, before: ReciteTake, told: List<Heard>): ReciteTake {
        told.forEach { if (it is Heard.Doubt) of.log.hear(it) }
        // Followed step by step: a mark can come and go within one piece of sound.
        val take = told.fold(before) { t, h -> t.hear(h).also { if (it !== t) of.log.follow(it) } }
        if (take === before) return before
        of.take = take
        val new = take.newsSince(before)
        val page = if (take.at == before.at) null
        else withContext(Dispatchers.IO) { quran.wordsByIds(listOf(take.at)).firstOrNull()?.page }
        if (page != null) of.lastOn[page] = take.at
        val now = SystemClock.elapsedRealtime()
        if (new != null) {
            toldAt = now
            if (manner.buzz && on) ReciteBuzz.buzz(getApplication())
            if (manner.knock && on) ReciteKnock.knock(getApplication())
        }
        _state.update {
            // One the reader has put right since, or has gone on from, is not told any more.
            val latest = new ?: it.latest?.takeIf { now - toldAt < TOLD_MS }?.let { l ->
                take.review.firstOrNull { item -> item.touches(l) }
            }
            val from = if (it.page == 0) of.startPage else it.page
            val left = when {
                // Who was to recite one place is not led back to it: it is over with the first words elsewhere.
                !of.cue.isEmpty() -> null
                page == null || page == from -> it.left
                take.moves == before.moves -> null
                before.at == 0 -> Left(Place(from), emptyList())
                else -> Left(Place(from, of.ids.ayahOf(before.at)), of.ids.mixUps(before.at, take.went))
            }
            it.copy(take = take, page = page ?: it.page, left = left, latest = latest)
        }
        return take
    }

    /** [part] tells apart the listenings of one recitation, whose doubts may go by the same names. */
    private fun heardOf(event: TilawaEvent, part: Int): Heard? = when (event) {
        is TilawaEvent.Position -> event.observed.firstOrNull()?.takeIf { event.state == "locked" }?.let {
            Heard.Place(at(it.spanStart), at(it.spanEnd), event.withdrawn.map(::at), off = it.per)
        }
        is TilawaEvent.Checker -> Heard.Doubt.of(
            "$part/${event.id}", at(event.location), event.errorClass, event.state, event.due, due = event.expected, heard = event.observed
        )
        else -> null
    }

    private fun at(ref: WordRef) = WordAt(ref.surah, ref.ayah, ref.word)

    private companion object {
        const val TAG = "Recite"
        /**
         * The listener decides about a word once the next is said, and about one left out two words on: it then takes about a
         * second instead of six. The app's own rules are measured with this (`ReciteReplayTest`).
         */
        val POLICY = SessionPolicy(
            confirm = SessionPolicy.Confirm.AfterNextWord,
            extra = mapOf("confirmOmission" to mapOf("afterWords" to 2))
        )
        /** The last 5 seconds of sound, for the start of the next surah. */
        const val KEPT_PIECES = 50
        /** Nothing recited for this long: the microphone is not left open. */
        const val QUIET_MS = 90_000L
        /** About a page of words. */
        const val LONGEST_PLACE = 150
        /** In a round, how long it is seen that a place was right, or was not and what its words are. */
        const val RIGHT_MS = 1_200L
        const val NOT_YET_MS = 3_500L
        /** How long the bar speaks of a word to look at again while the recitation goes on. */
        const val TOLD_MS = 8_000L

        @Volatile private var cachedIds: WordIds? = null

        fun wordIds(quran: QuranRepository): WordIds = cachedIds ?: run {
            val first = quran.firstWordIds()
            val index = quran.ayahIndex
            // After the last verse's words comes its number marker.
            val end = first.last() + (quran.ayahById(first.size)?.wordsCount ?: 1) + 1
            WordIds(
                surahOf = IntArray(first.size + 1) { if (it == 0) 0 else index.surahOf(it) },
                firstWord = IntArray(first.size + 2) { if (it == 0) 0 else if (it <= first.size) first[it - 1] else end }
            ).also { cachedIds = it }
        }
    }
}
