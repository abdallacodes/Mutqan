package com.example.mutqan.domain.recite

/**
 * A passage to recite on its own, from the word [from] to the word [to]. The page shows the words of [cue] before it, for the
 * reader to go on from; it is empty where nothing comes before, and for a portion of the day.
 */
data class RecitePart(val cue: IntRange, val from: Int, val to: Int) {

    /**
     * Whether the reader is through with it: its last word is finished and they went on a little, or paused there. The
     * listener judges a word by those after it, so a passage that ends within a verse goes on for [AFTER] words. Who went on
     * without that word for long, or until they stop, is through as well; but who left a portion for a verse like one in it is
     * not, and the page shows them the way back.
     */
    fun isOver(take: ReciteTake, ids: WordIds, quietMs: Long): Boolean {
        if (to !in take.shown) {
            return take.at > to && (!cue.isEmpty() || take.went <= to) && (quietMs >= PASSED_MS || ids.count(to + 1..take.at) > PAST)
        }
        val end = (1..AFTER).fold(to) { word, _ -> if (word == ids.lastOf(ids.ayahOf(word))) word else ids.after(word) }
        return take.at >= end && end in take.shown || quietMs >= PAUSE_MS
    }

    companion object {
        /** The whole of the [verses], which follow one another, from their first word on. */
        fun of(verses: IntRange, ids: WordIds): RecitePart = RecitePart(IntRange.EMPTY, ids.firstOf(verses.first), ids.lastOf(verses.last))

        /** The [places] once more, from a few words before the first of them. */
        fun around(places: List<ReviewItem>, ids: WordIds): RecitePart {
            val first = places.minOf { it.firstWordId }
            var start = first
            repeat(CUE) { ids.before(start).let { if (it > 0 && ids.isSameSurah(it, first)) start = it } }
            return RecitePart(start until first, first, places.maxOf { it.lastWordId })
        }

        /**
         * The [places] in the order of the Mushaf, those to be recited in one go together: where one is over, the words to go on
         * from to the next would be the same again.
         */
        fun rounds(places: List<ReviewItem>, ids: WordIds): List<List<ReviewItem>> {
            val out = ArrayList<MutableList<ReviewItem>>()
            for (place in places.sortedBy { it.firstWordId }) {
                val before = out.lastOrNull()
                val end = before?.maxOf { it.lastWordId } ?: 0
                val follows = before != null && ids.isSameSurah(end, place.firstWordId) && ids.count(end + 1 until place.firstWordId) <= CUE + AFTER
                if (follows) before.add(place) else out += mutableListOf(place)
            }
            return out
        }

        /** So many words are shown before a place: enough to know where one is. */
        private const val CUE = 4
        private const val AFTER = 2
        private const val PAST = 12
        private const val PAUSE_MS = 1_500L
        private const val PASSED_MS = 3_000L
    }
}
