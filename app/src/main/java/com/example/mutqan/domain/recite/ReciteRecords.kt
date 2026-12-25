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
 * only is not kept ([Certainty.PASSING]).
 */
class ReciteLog(private val ids: WordIds) {
    private var take = ReciteTake(ids)
    private val marked = LinkedHashMap<Int, ReviewItem>()
    private val byHand = HashSet<Int>()

    val words: Int get() = take.wordsRead

    fun follow(take: ReciteTake) {
        if (take.review != this.take.review) for (place in take.review) if (place.isKept) marked[place.firstWordId] = place
        this.take = take
    }

    /** The user uncovered this verse to look at it: saying it then shows nothing about their memory. */
    fun shownByHand(ayahId: Int) { byHand += ayahId }

    /** A mark that went while its words were not said was none: the reader had gone elsewhere, or the listener thought better of it. */
    fun places(): List<NotedPlace> {
        val left = take.review.filter { it.isKept }
        val right = ArrayList<ReviewItem>()
        for (item in marked.values) {
            if ((left + right).any { it.touches(item) }) continue
            if ((item.firstWordId..item.lastWordId).all { ids.isMarker(it) || it in take.read }) right += item
        }
        return (left.map { NotedPlace(it, putRight = false) } + right.map { NotedPlace(it, putRight = true) })
            .sortedBy { it.item.firstWordId }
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

    /** Whether the word was said from memory; a verse's number is always taken for said. */
    fun saidFromMemory(wordId: Int): Boolean = ids.isMarker(wordId) || wordId in take.read && ids.ayahOf(wordId) !in byHand

    private val ReviewItem.isKept get() = certainty != Certainty.PASSING

    private companion object {
        const val PASSED_OVER = 3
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
        val places = noted.map { it.item }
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

    /** The listener marks the same slip a word early or late from one time to the next. */
    private fun isBeside(a: ReviewItem, b: ReviewItem): Boolean =
        abs(a.firstWordId - b.firstWordId) <= 1 && a.firstWordId == a.lastWordId && b.firstWordId == b.lastWordId
}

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
