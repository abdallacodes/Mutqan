package com.example.mutqan.ui.recite

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.example.mutqan.R
import com.example.mutqan.data.SurahData
import com.example.mutqan.domain.recite.ReviewItem
import com.example.mutqan.domain.recite.ReviewKind
import com.example.mutqan.quran.MushafSpan
import com.example.mutqan.quran.QuranRepository
import com.example.mutqan.quran.QuranWord
import com.example.mutqan.ui.components.MushafText

/** The words of a marked place with two before and two after, so it is known at a glance, and where they stand. */
@Immutable
class PlaceWords(val item: ReviewItem, val words: List<QuranWord>, val first: QuranWord, val ayahId: Int) {
    val page: Int get() = first.page
    val surah: Int get() = first.surah

    companion object {
        /** Reads the words of [item] from the Mushaf; null when it is not one of its places. Not for the main thread. */
        fun of(item: ReviewItem, quran: QuranRepository): PlaceWords? {
            val last = minOf(item.lastWordId, item.firstWordId + MOST_WORDS - 1)
            val words = quran.wordsByIds(((item.firstWordId - AROUND).coerceAtLeast(1)..last + AROUND).toList()).sortedBy { it.id }
            val first = words.firstOrNull { it.id == item.firstWordId } ?: return null
            return PlaceWords(item, words, first, quran.ayah(first.surah, first.ayah)?.id ?: return null)
        }

        private const val AROUND = 2
        /** A longer passage is cut short. */
        const val MOST_WORDS = 10
    }
}

@Composable
internal fun PlaceWords.reference(): String = stringResource(R.string.peek_group_ayah_ref, SurahData.nameOf(first.surah), first.ayah)

@Composable
internal fun ReviewKind.label(): String = stringResource(
    when (this) {
        ReviewKind.MISSED -> R.string.recite_kind_missed
        ReviewKind.OTHER -> R.string.recite_kind_other
        ReviewKind.EXTRA -> R.string.recite_kind_extra
        ReviewKind.PROMPTED -> R.string.recite_kind_prompted
        ReviewKind.PAUSED -> R.string.recite_kind_paused
    }
)

/** The words in the Mushaf's script, those of the place itself marked: in red only where something went wrong. */
@Composable
internal fun PlaceText(place: PlaceWords, modifier: Modifier = Modifier) {
    val item = place.item
    val mark = if (item.kind.isSlip) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    val span = remember(place) {
        val cut = item.lastWordId - item.firstWordId >= PlaceWords.MOST_WORDS
        if (cut) MushafSpan.of(place.words.filter { it.id < item.firstWordId + PlaceWords.MOST_WORDS }) + MushafSpan.More
        else MushafSpan.of(place.words)
    }
    val colors = remember(place, mark) {
        place.words.filter { it.id in item.firstWordId..item.lastWordId }.associate { it.id to mark }
    }
    MushafText(span = span, modifier = modifier.fillMaxWidth(), size = 22.sp, wordColors = colors, maxLines = 3)
}
