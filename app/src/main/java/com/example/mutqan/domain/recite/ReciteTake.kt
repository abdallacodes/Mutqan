package com.example.mutqan.domain.recite

/** A word as the listener names it: its surah, its verse and its place in the verse, all from 1. */
data class WordAt(val surah: Int, val ayah: Int, val word: Int)

/**
 * Our Mushaf's word ids for the listener's words. Both arrays go by verse id (0 is unused); [firstWord] has one entry more,
 * where a verse after the last would begin. The ids run on through the whole Quran, and a verse's number marker has one too,
 * after its last word.
 */
class WordIds(private val surahOf: IntArray, private val firstWord: IntArray) {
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

    /** The last word of verse [ayahId] that is read; its number marker comes after it. */
    fun lastOf(ayahId: Int): Int = firstWord[ayahId + 1] - 2

    fun ayahOf(wordId: Int): Int {
        val i = firstWord.binarySearch(wordId, 1, firstWord.size)
        return if (i >= 0) i else -i - 2
    }

    fun isMarker(wordId: Int): Boolean = wordId == lastOf(ayahOf(wordId)) + 1

    private companion object {
        const val SURAHS = 114
    }
}

enum class ReviewKind {
    /** A word or more that was passed over. */
    MISSED,
    /** Something else was heard in its place. */
    OTHER,
    /** Something was added at it. */
    EXTRA
}

/** What to look at again: the words [firstWordId] to [lastWordId]. */
data class ReviewItem(val kind: ReviewKind, val firstWordId: Int, val lastWordId: Int)

/** What the listener says as the recitation goes on, with no more of it than the page needs. */
sealed interface Heard {
    /** The words [from] to [to] have been recited; [withdrawn] were thought to be and are not. */
    data class Place(val from: WordAt, val to: WordAt, val withdrawn: List<WordAt> = emptyList()) : Heard

    /**
     * A possible mistake at [at]. It counts once [sure]; [over] says it was none (the reader put it right, or it could not
     * be judged). [id] is the same each time it is spoken of.
     */
    data class Doubt(val id: String, val kind: ReviewKind, val at: WordAt, val sure: Boolean, val over: Boolean) : Heard
}

/**
 * One recitation as heard so far. What was recited is [read] (word ids, the number marker of a finished verse with them) and
 * is shown on the covered page. What was passed over stays covered, so the reader can still go back and say it.
 */
class ReciteTake private constructor(
    private val ids: WordIds,
    val read: Set<Int>,
    private val doubts: Map<String, Doubted>,
    /** The first word of the stretch being recited, and the earliest one heard: nothing before it is a mistake. */
    private val stretch: Int,
    private val earliest: Int,
    /** The word reached, 0 before any is heard. */
    val at: Int
) {
    private class Doubted(val item: ReviewItem, val sure: Boolean)

    constructor(ids: WordIds) : this(ids, emptySet(), emptyMap(), 0, Int.MAX_VALUE, 0)

    /** What to look at again, in the order of the Mushaf. */
    val review: List<ReviewItem> = doubts.values.filter { it.sure }.map { it.item }.distinct().sortedBy { it.firstWordId }

    /** The words of [review], for marking them on the page. */
    val reviewWords: Set<Int> = review.flatMapTo(HashSet()) { it.firstWordId..it.lastWordId }

    val wordsRead: Int by lazy { read.count { !ids.isMarker(it) } }

    fun hear(heard: Heard): ReciteTake = when (heard) {
        is Heard.Place -> reach(heard)
        is Heard.Doubt -> doubt(heard)
    }

    private fun reach(place: Heard.Place): ReciteTake {
        val from = ids.of(place.from)
        val to = ids.of(place.to)
        if (from == 0 || to < from) return this
        val end = if (to == ids.lastOf(ids.ayahOf(to))) to + 1 else to
        val back = place.withdrawn.mapTo(HashSet()) { ids.of(it) }
        return ReciteTake(ids, read - back + (from..end), doubts, from, minOf(earliest, from), to)
    }

    private fun doubt(d: Heard.Doubt): ReciteTake {
        val word = ids.of(d.at)
        if (d.over || word == 0 || word < earliest) {
            return if (d.id in doubts) ReciteTake(ids, read, doubts - d.id, stretch, earliest, at) else this
        }
        // The first time it is spoken of the reader has just gone on past the gap, so that is where the gap ends.
        val item = doubts[d.id]?.item?.copy(kind = d.kind) ?: ReviewItem(
            kind = d.kind,
            firstWordId = word,
            lastWordId = if (d.kind == ReviewKind.MISSED && stretch > word) lastBefore(stretch) else word
        )
        // A verse begins and is broken off for another: its opening sounds had counted as read.
        val shown = if (d.sure && d.kind == ReviewKind.MISSED && stretch > word) read - (word until stretch) else read
        return ReciteTake(ids, shown, doubts + (d.id to Doubted(item, d.sure || doubts[d.id]?.sure == true)), stretch, earliest, at)
    }

    private fun lastBefore(wordId: Int): Int = if (ids.isMarker(wordId - 1)) wordId - 2 else wordId - 1
}
