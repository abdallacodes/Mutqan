package com.example.mutqan.domain.recite

import kotlin.math.abs

/** A place marked during a recitation. [putRight]: the reader said it right a moment later, and its mark went. */
data class NotedPlace(val item: ReviewItem, val putRight: Boolean)

/** One recitation as it is kept: when it began, how long it went on, the verses recited (by id) and the places marked. */
data class Recitation(
    val startedAt: Long,
    val millis: Long,
    val words: Int,
    val passages: List<IntRange>,
    val places: List<NotedPlace>,
    val id: Int = 0
)

/** A place that was marked in one recitation or more, [times] of them, from [firstAt] to [lastAt]. */
data class Mistake(
    val kind: ReviewKind,
    val firstWordId: Int,
    val lastWordId: Int,
    val times: Int,
    val firstAt: Long,
    val lastAt: Long,
    /** The recitation that went over it without it; 0 while it is open. */
    val correctedAt: Long = 0L,
    val id: Int = 0
) {
    val isCorrected: Boolean get() = correctedAt != 0L
    val item: ReviewItem get() = ReviewItem(kind, firstWordId, lastWordId)
}

/**
 * What is kept of a recitation while it goes on: every place that was marked, also those put right since. With the phone
 * buzzing at each, most are put right at once, and a history without them would be nearly empty. What was tinted for a moment
 * only is not kept ([Certainty.PASSING]). The words the reader asked for, and those they paused before, are kept with the
 * places, though they are no mistakes. [cue]: words the page showed from the start.
 */
class ReciteLog(private val ids: WordIds, private val cue: IntRange = IntRange.EMPTY) {
    private var take = ReciteTake(ids, cue)
    private val marked = LinkedHashMap<Int, ReviewItem>()
    private val byHand = HashSet<Int>()
    private val doubts = HashMap<Pair<ReviewKind, Int>, Heard.Doubt>()
    /** With a [Sheikh]: the words he had the reader say again, those he then recited himself, and all that were heard from him. */
    private val insisted = HashSet<Int>()
    private val told = HashSet<Int>()
    private val given = HashSet<Int>()

    val words: Int get() = take.wordsRead - ids.count(cue)

    /** The reader looked at a verse, or asked for a word. */
    val isHelped: Boolean get() = byHand.isNotEmpty() || take.prompted.isNotEmpty() || told.isNotEmpty()

    fun follow(take: ReciteTake) {
        if (take.review != this.take.review) for (place in take.review) if (place.isKept) marked[place.firstWordId] = place
        this.take = take
    }

    /** What the listener doubts, for [soundsAt]: the latest it says of a word, unless it had confirmed another before. */
    fun hear(doubt: Heard.Doubt) {
        if (doubt.sounds == null || doubt.kind == ReviewKind.MISSED) return
        val key = doubt.kind to ids.of(doubt.at)
        if (doubt.sure || doubts[key]?.sure != true) doubts[key] = doubt
    }

    /** What was heard at [item] in place of its first word, or besides it; null where the listener does not say. */
    fun soundsAt(item: ReviewItem): Sounds? = doubts[item.kind to item.firstWordId]?.sounds

    /** The user uncovered this verse to look at it: saying it then shows nothing about their memory. */
    fun shownByHand(ayahId: Int) { byHand += ayahId }

    /** The sheikh had the reader say [word] again. */
    fun insisted(word: Int) { insisted += word }

    /** He recited [word], which the reader did not find, and those after it up to [last]: they say these after him. */
    fun told(word: Int, last: Int) {
        told += word
        given += word..last
    }

    /** They had said [word] well after all. */
    fun cleared(word: Int) {
        marked.values.removeAll { abs(it.firstWordId - word) <= BESIDE }
        insisted -= word
    }

    /**
     * A mark that went while its words were not said was none: the reader had gone elsewhere, or the listener thought better of
     * it. Not so where a sheikh insisted on them. And who said them only after he had recited them has not put them right.
     */
    fun places(): List<NotedPlace> {
        val left = take.review.filter { it.isKept }.toMutableList()
        val right = ArrayList<ReviewItem>()
        for (item in marked.values) {
            if ((left + right).any { it.touches(item) }) continue
            val words = (item.firstWordId..item.lastWordId).filter { !ids.isMarker(it) }
            if (words.any { it in told } || item.firstWordId in insisted && !take.read.containsAll(words)) left += item
            else if (take.read.containsAll(words)) right += item
        }
        val slips = left.map { NotedPlace(it, putRight = false) } + right.map { NotedPlace(it, putRight = true) }
        val others = runs(take.prompted + told).map { ReviewItem(ReviewKind.PROMPTED, it.first, it.last) } +
            (take.paused - told).map { ReviewItem(ReviewKind.PAUSED, it, it) }
        return (slips + others.filter { o -> slips.none { it.item.touches(o) } }.map { NotedPlace(it, putRight = false) })
            .sortedBy { it.item.firstWordId }
    }

    /** Words asked for one after the other are one place. */
    private fun runs(words: Set<Int>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (word in words.sorted()) {
            val before = out.lastOrNull()
            if (before != null && ids.after(before.last) == word) out[out.lastIndex] = before.first..word else out += word..word
        }
        return out
    }

    /** The verses recited, a few passed over not parting them (those are among the [places]). */
    fun passages(): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (ayah in take.read.mapTo(sortedSetOf()) { ids.ayahOf(it) }) {
            val before = out.lastOrNull()
            if (before != null && ayah - before.last <= PASSED_OVER + 1) out[out.lastIndex] = before.first..ayah
            else out += ayah..ayah
        }
        return out
    }

    /** Whether [place] was recited from memory, with no mistake in it. */
    fun isRight(place: ReviewItem): Boolean =
        (place.firstWordId..place.lastWordId).all(::saidFromMemory) && places().none { it.item.kind.isSlip && it.item.touches(place) }

    /** Whether the word was said from memory; a verse's number is always taken for said. */
    fun saidFromMemory(wordId: Int): Boolean =
        ids.isMarker(wordId) || wordId in take.read && wordId !in cue && wordId !in take.prompted && wordId !in given && ids.ayahOf(wordId) !in byHand

    private val ReviewItem.isKept get() = certainty != Certainty.PASSING

    private companion object {
        const val PASSED_OVER = 3
        const val BESIDE = 2
    }
}

/** The mistakes kept from one recitation to the next. */
object MistakeBook {
    /**
     * What changes in [kept] with a recitation begun at [at] that marked [noted]: a place marked again counts once more and
     * is open again, and an open one whose words were all [said] without a mark is corrected. New ones have no id yet.
     *
     * One recited well once is enough (the owner's rule, 2026-12-25), but not a word put right a moment after its mark.
     */
    fun after(kept: List<Mistake>, noted: List<NotedPlace>, at: Long, said: (Int) -> Boolean): List<Mistake> {
        val places = noted.map { it.item }.filter { it.kind.isSlip }
        val changed = LinkedHashMap<Int, Mistake>()
        val new = ArrayList<Mistake>()
        for (place in places) {
            val i = kept.indices.firstOrNull { kept[it].firstWordId == place.firstWordId }
                ?: kept.indices.firstOrNull { k -> k !in changed && isBeside(kept[k].item, place) && places.none { it.firstWordId == kept[k].firstWordId } }
            if (i == null) {
                new += Mistake(place.kind, place.firstWordId, place.lastWordId, times = 1, firstAt = at, lastAt = at)
            } else {
                val m = kept[i]
                changed[i] = m.copy(
                    kind = place.kind, firstWordId = place.firstWordId, lastWordId = place.lastWordId,
                    times = m.times + 1, lastAt = at, correctedAt = 0L
                )
            }
        }
        kept.forEachIndexed { i, m ->
            if (i in changed || m.isCorrected) return@forEachIndexed
            if (places.any { it.touches(m.item) || isBeside(it, m.item) }) return@forEachIndexed
            if ((m.firstWordId..m.lastWordId).all(said)) changed[i] = m.copy(correctedAt = at)
        }
        return changed.values + new
    }

    /**
     * What becomes in [kept] of [place], noted in the recitation begun at [at], once the reader has said how it was: a slip, or
     * read right; null takes their word back, and leaves it as if nothing had been noted. [before]: the mistakes as they were
     * before that recitation, since the place may have been an old one.
     */
    fun settled(kept: List<Mistake>, before: List<Mistake>, place: ReviewItem, at: Long, slip: Boolean?): Settled {
        fun List<Mistake>.at(place: ReviewItem) =
            firstOrNull { it.firstWordId == place.firstWordId } ?: firstOrNull { isBeside(it.item, place) }
        val old = before.at(place)
        val now = if (old != null) kept.firstOrNull { it.id == old.id } else kept.filter { it.firstAt == at }.at(place)
        if (slip == true) {
            val first = old?.let { it.copy(times = it.times + 1) } ?: Mistake(place.kind, place.firstWordId, place.lastWordId, times = 1, firstAt = at, lastAt = at)
            return Settled(
                put = first.copy(
                    kind = place.kind, firstWordId = place.firstWordId, lastWordId = place.lastWordId,
                    lastAt = at, correctedAt = 0L, id = now?.id ?: first.id
                )
            )
        }
        return when {
            // Taken out of the history meanwhile, or never in it.
            now == null -> Settled()
            old == null -> Settled(gone = now)
            // It had been a mistake before, and this time it was read right.
            slip == false && !old.isCorrected -> Settled(put = old.copy(correctedAt = at))
            else -> Settled(put = old)
        }
    }

    /** The listener marks the same slip a word early or late from one time to the next. */
    private fun isBeside(a: ReviewItem, b: ReviewItem): Boolean =
        abs(a.firstWordId - b.firstWordId) <= 1 && a.firstWordId == a.lastWordId && b.firstWordId == b.lastWordId
}

/** One mistake to keep, or to take out. */
class Settled(val put: Mistake? = null, val gone: Mistake? = null)

/** Passages and places as the text they are stored in: `1-7,20-25` and `kind:first:last:putRight` parted by commas. */
object ReciteCodec {
    fun passages(of: List<IntRange>): String = of.joinToString(",") { "${it.first}-${it.last}" }

    fun passages(text: String): List<IntRange> = text.split(',').mapNotNull { part ->
        val ends = part.split('-').mapNotNull(String::toIntOrNull)
        if (ends.size == 2 && ends[0] in 1..ends[1]) ends[0]..ends[1] else null
    }

    fun places(of: List<NotedPlace>): String =
        of.joinToString(",") { p -> listOf(p.item.kind.code, p.item.firstWordId, p.item.lastWordId, if (p.putRight) 1 else 0).joinToString(":") }

    fun places(text: String): List<NotedPlace> = text.split(',').mapNotNull { part ->
        val n = part.split(':').mapNotNull(String::toIntOrNull)
        if (n.size != 4 || n[1] < 1 || n[2] < n[1]) return@mapNotNull null
        NotedPlace(ReviewItem(ReviewKind.of(n[0]) ?: return@mapNotNull null, n[1], n[2]), putRight = n[3] == 1)
    }
}
