package com.example.mutqan.domain.audio

import android.content.Context
import com.example.mutqan.domain.recite.WordIds
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What to play of the recording of a verse: from [fromMs] to [toMs], null for its end. */
data class VersePart(val ayahId: Int, val fromMs: Long = 0, val toMs: Long? = null)

/**
 * When each word begins in a reciter's recordings, one file for each verse, so that some words of a verse can be played on
 * their own (`assets/recitation/words`, made by `scripts/build_word_times.py`). [times]: hundredths of a second, for each
 * word of the Quran without the number markers.
 */
class WordTimes(private val ids: WordIds, private val times: ShortArray) {

    /** What to play for [words]: of a word whose time is not known a little more, from before it or up to after it. */
    fun parts(words: IntRange): List<VersePart> = (ids.ayahOf(words.first)..ids.ayahOf(words.last)).map { verse ->
        val first = ids.firstOf(verse)
        val last = ids.lastOf(verse)
        VersePart(
            verse,
            fromMs = if (words.first <= first) 0 else (words.first downTo first + 1).firstNotNullOfOrNull { at(it, verse) } ?: 0,
            // The next word begins with the lips closing on the one before.
            toMs = if (words.last >= last) null else (words.last + 1..last).firstNotNullOfOrNull { at(it, verse) }?.minus(BEFORE_NEXT_MS)
        )
    }

    /** Before a word come as many markers as verses. */
    private fun at(word: Int, verse: Int): Long? =
        times.getOrNull(word - verse)?.let { it.toInt() and UNKNOWN }?.takeIf { it != UNKNOWN }?.times(10L)

    companion object {
        private const val UNKNOWN = 0xFFFF
        private const val BEFORE_NEXT_MS = 40L

        /** Those of [reciter]; null when they are not known. */
        fun of(context: Context, reciter: Reciter, ids: WordIds): WordTimes? = try {
            val bytes = context.assets.open("recitation/words/${reciter.id}.bin").use { it.readBytes() }
            WordTimes(ids, ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) })
        } catch (_: IOException) {
            null
        }
    }
}
