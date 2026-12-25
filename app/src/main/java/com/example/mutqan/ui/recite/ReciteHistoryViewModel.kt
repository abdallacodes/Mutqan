package com.example.mutqan.ui.recite

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.mutqan.domain.recite.Mistake
import com.example.mutqan.domain.recite.NotedPlace
import com.example.mutqan.domain.recite.Recitation
import com.example.mutqan.domain.recite.RecitationsRepository
import com.example.mutqan.domain.recite.ReviewItem
import com.example.mutqan.quran.QuranRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.util.concurrent.ConcurrentHashMap

@Immutable
class MistakeRow(val mistake: Mistake, val place: PlaceWords)

/** The mistakes of one surah, in the order of its verses. */
@Immutable
class SurahMistakes(val surah: Int, val rows: List<MistakeRow>)

@Immutable
data class ReciteHistoryState(
    val open: List<SurahMistakes> = emptyList(),
    val corrected: List<SurahMistakes> = emptyList(),
    val recitations: List<Recitation> = emptyList(),
    val isLoaded: Boolean = false
)

/** What became of a place since the recitation that marked it. */
enum class PlaceNow { OPEN, CORRECTED, REMOVED }

@Immutable
class NotedRow(val noted: NotedPlace, val place: PlaceWords, val now: PlaceNow)

/** The recitations listened to, and the mistakes in them by surah: those still open, and those corrected since. */
class ReciteHistoryViewModel(app: Application) : AndroidViewModel(app) {
    private val quran = QuranRepository.getInstance(app)
    private val repo = RecitationsRepository.create(app)
    private val places = ConcurrentHashMap<ReviewItem, PlaceWords>()

    val state = combine(repo.mistakes(), repo.recitations()) { mistakes, recitations ->
        val (corrected, open) = mistakes.partition { it.isCorrected }
        ReciteHistoryState(bySurah(open), bySurah(corrected), recitations, isLoaded = true)
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReciteHistoryState())

    private fun bySurah(mistakes: List<Mistake>): List<SurahMistakes> =
        mistakes.sortedBy { it.firstWordId }
            .mapNotNull { m -> placeOf(m.item)?.let { MistakeRow(m, it) } }
            .groupBy { it.place.surah }
            .map { (surah, rows) -> SurahMistakes(surah, rows) }

    private fun placeOf(item: ReviewItem): PlaceWords? =
        places[item] ?: PlaceWords.of(item, quran)?.also { places[item] = it }

    /** The places marked in [recitation], each with what became of it. Not for the main thread. */
    fun placesOf(recitation: Recitation, state: ReciteHistoryState): List<NotedRow> {
        fun List<SurahMistakes>.has(item: ReviewItem) = any { s -> s.rows.any { it.mistake.item.touches(item) } }
        return recitation.places.mapNotNull { noted ->
            val now = when {
                state.open.has(noted.item) -> PlaceNow.OPEN
                state.corrected.has(noted.item) -> PlaceNow.CORRECTED
                else -> PlaceNow.REMOVED
            }
            placeOf(noted.item)?.let { NotedRow(noted, it, now) }
        }
    }

    suspend fun remove(mistake: Mistake) = repo.remove(mistake)

    suspend fun putBack(mistake: Mistake) = repo.putBack(mistake)

    suspend fun remove(recitation: Recitation): List<Mistake> = repo.remove(recitation)

    suspend fun putBack(recitation: Recitation, mistakes: List<Mistake>) = repo.putBack(recitation, mistakes)
}
