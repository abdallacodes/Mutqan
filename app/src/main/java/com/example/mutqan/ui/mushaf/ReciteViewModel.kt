package com.example.mutqan.ui.mushaf

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.mutqan.domain.recite.Heard
import com.example.mutqan.domain.recite.Hearing
import com.example.mutqan.domain.recite.HearingWatch
import com.example.mutqan.domain.recite.ReciteBuzz
import com.example.mutqan.domain.recite.ReciteEngine
import com.example.mutqan.domain.recite.ReciteKnock
import com.example.mutqan.domain.recite.NotedPlace
import com.example.mutqan.domain.recite.RecitationsRepository
import com.example.mutqan.domain.recite.ReciteLog
import com.example.mutqan.domain.recite.ReciteSound
import com.example.mutqan.domain.recite.ReciteTake
import com.example.mutqan.domain.recite.ReviewItem
import com.example.mutqan.domain.recite.VoiceMeter
import com.example.mutqan.domain.recite.WordAt
import com.example.mutqan.domain.recite.WordIds
import com.example.mutqan.quran.QuranRepository
import dev.tilawa.Passage
import dev.tilawa.SessionPolicy
import dev.tilawa.TilawaEvent
import dev.tilawa.TilawaSession
import dev.tilawa.WordRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RecitePhase { OFF, STARTING, LISTENING }

/** Why listening stopped by itself. */
enum class ReciteStop { QUIET, FAILED }

/** Where the reader was when their voice went on elsewhere, and which two verses they may have [mixUps] of, the likeliest first. */
data class Left(val place: Place, val mixUps: List<Pair<Int, Int>>)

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
    /** Once it has ended: every place that was marked, also those put right on the way. */
    val places: List<NotedPlace> = emptyList(),
    /** The recitation has ended and there is something to say about it. */
    val ended: Boolean = false,
    val stopped: ReciteStop? = null
) {
    val listening: Boolean get() = phase != RecitePhase.OFF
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
    @Volatile private var buzzes = false
    @Volatile private var knocks = false
    /** Counts the recitations, so that one cancelled does not end the next. */
    @Volatile private var run = 0
    /** The page the reader asked to go back to, until the listening has done so. */
    @Volatile private var backTo = 0
    /** The surah the reader said is coming, likewise. */
    @Volatile private var chosen = 0

    /**
     * One recitation while it goes on: [startedAt] by the clock, the rest since the phone started. [begins]: the first verse
     * on the page of each surah that is on it.
     */
    private class Listening(val ids: WordIds, val startPage: Int, val begins: Map<Int, Int>) {
        val log = ReciteLog(ids)
        /** The last word said on each page. */
        val lastOn = HashMap<Int, Int>()
        val startedAt = System.currentTimeMillis()
        val began = SystemClock.elapsedRealtime()
        var lastWordAt = began
    }

    /**
     * Listens from the first of the [pages] in view on. [covered]: no word is shown as it is said. [buzz], [knock]: how the
     * phone tells of a place to look at again, once its mark has held.
     */
    fun start(pages: List<Int>, covered: Boolean, buzz: Boolean, knock: Boolean) {
        if (job?.isActive == true) return
        on = true
        backTo = 0
        chosen = 0
        buzzes = buzz
        knocks = knock
        if (knock) ReciteKnock.load(getApplication())
        _level.value = 0f
        val mine = ++run
        _state.value = ReciteUiState(phase = RecitePhase.STARTING, covered = covered)
        job = viewModelScope.launch {
            var stopped: ReciteStop? = null
            var heard: Listening? = null
            try {
                val ids = withContext(Dispatchers.IO) { wordIds(quran) }
                val verses = withContext(Dispatchers.IO) { pages.flatMap { quran.ayahsOnPage(it) } }
                val first = verses.firstOrNull()
                val new = Listening(ids, pages.first(), begins = verses.groupBy({ it.surah }, { it.ayah }).mapValues { it.value.min() })
                heard = new
                listening = new
                if (first != null) {
                    if (new.begins.size > 1) _state.update { it.copy(surahs = new.begins.keys.toList(), expected = first.surah) }
                    stopped = listen(ids, first.surah, first.ayah, new, mine)
                }
            } catch (e: Exception) {
                if (!isActive) throw e
                Log.w(TAG, "listening failed", e)
                stopped = ReciteStop.FAILED
            } finally {
                if (mine == run) {
                    on = false
                    listening = null
                    _level.value = 0f
                    _state.update {
                        it.copy(
                            phase = RecitePhase.OFF, take = it.take?.ended(), latest = null, hearing = Hearing.FINE, stopped = stopped,
                            places = heard?.log?.places().orEmpty(), ended = (it.take?.wordsRead ?: 0) > 0
                        )
                    }
                }
                // Also when the page was left, or covered again, before it was stopped.
                heard?.let { withContext(NonCancellable) { recitations.keep(it.log, it.startedAt, it.lastWordAt - it.began) } }
            }
        }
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
        if (!_state.value.listening || _state.value.page != 0) return
        chosen = surah
        _state.update { it.copy(expected = surah) }
    }

    /** Ends the recitation; what was still in doubt is decided first. */
    fun stop() { on = false }

    /** The user has seen how it went, or asks to see it again. */
    fun showEnd(show: Boolean) = _state.update { it.copy(ended = show) }

    /** The user has been told why it stopped. */
    fun toldWhy() = _state.update { it.copy(stopped = null) }

    /** The page is covered again, or shown: nothing of the recitation stays on it, and one going on is dropped. */
    fun forget() {
        run++
        on = false
        job?.cancel()
        job = null
        _state.value = ReciteUiState()
    }

    override fun onCleared() {
        on = false
        ReciteKnock.release()
    }

    private suspend fun listen(ids: WordIds, surah: Int, fromAyah: Int, of: Listening, mine: Int): ReciteStop? {
        var take = ReciteTake(ids)
        var part = 0
        var session = session(surah, fromAyah)
        var stopped: ReciteStop? = null
        try {
            // A scope of its own, so a microphone that fails is an error to show, not a crash.
            coroutineScope {
                val sound = Channel<FloatArray>(Channel.UNLIMITED)
                launch(Dispatchers.IO) {
                    try {
                        ReciteSound.listen({ on && mine == run }) { sound.trySend(it) }
                    } finally {
                        sound.close()
                    }
                }
                _state.update { it.copy(phase = RecitePhase.LISTENING, take = take) }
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
                for (pcm in sound) {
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
                            of.log.follow(take)
                            of.lastWordAt = SystemClock.elapsedRealtime()
                            _state.update { it.copy(take = take, page = back, left = null, latest = null) }
                        }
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
                    _level.value = voice.level
                    val hearing = if (take.closed) Hearing.FINE else watch.hear(time.ms, voice.spokenMs, take.at)
                    if (hearing != _state.value.hearing) _state.update { it.copy(hearing = hearing) }
                    if (take.at != before) of.lastWordAt = SystemClock.elapsedRealtime()
                    else if (on && SystemClock.elapsedRealtime() - of.lastWordAt > QUIET_MS) {
                        stopped = ReciteStop.QUIET
                        on = false
                    }
                }
                heard(of, take, session.end().mapNotNull { heardOf(it, part) })
            }
        } finally {
            withContext(NonCancellable) { session.dispose() }
        }
        return stopped
    }

    private suspend fun session(surah: Int, fromAyah: Int): TilawaSession {
        val last = withContext(Dispatchers.IO) { quran.surah(surah)?.versesCount } ?: fromAyah
        return ReciteEngine.start(getApplication(), Passage(surah, fromAyah, last), POLICY)
    }

    private suspend fun heard(of: Listening, before: ReciteTake, told: List<Heard>): ReciteTake {
        // Followed step by step: a mark can come and go within one piece of sound.
        val take = told.fold(before) { t, h -> t.hear(h).also { if (it !== t) of.log.follow(it) } }
        if (take === before) return before
        val new = take.newsSince(before)
        val page = if (take.at == before.at) null
        else withContext(Dispatchers.IO) { quran.wordsByIds(listOf(take.at)).firstOrNull()?.page }
        if (page != null) of.lastOn[page] = take.at
        val now = SystemClock.elapsedRealtime()
        if (new != null) {
            toldAt = now
            if (buzzes && on) ReciteBuzz.buzz(getApplication())
            if (knocks && on) ReciteKnock.knock(getApplication())
        }
        _state.update {
            // One the reader has put right since, or has gone on from, is not told any more.
            val latest = new ?: it.latest?.takeIf { now - toldAt < TOLD_MS }?.let { l ->
                take.review.firstOrNull { item -> item.touches(l) }
            }
            val from = if (it.page == 0) of.startPage else it.page
            val left = when {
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
