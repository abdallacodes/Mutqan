package com.example.mutqan.domain.recite

import android.content.Context
import com.example.mutqan.data.local.AppDatabase
import com.example.mutqan.data.local.dao.ReciteDao
import com.example.mutqan.data.local.entity.RecitationEntity
import com.example.mutqan.data.local.entity.ReciteMistakeEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The recitations listened to, and the mistakes known from them (see [MistakeBook] for when one is corrected). */
class RecitationsRepository(private val dao: ReciteDao) {

    fun recitations(): Flow<List<Recitation>> = dao.observeRecitations().map { rows -> rows.map(::recitation) }

    fun mistakes(): Flow<List<Mistake>> = dao.observeMistakes().map { rows -> rows.mapNotNull(::mistake) }

    /** The mistakes not corrected yet, in the order of the Mushaf. */
    suspend fun openMistakes(): List<Mistake> = dao.allMistakes().mapNotNull(::mistake).filter { !it.isCorrected }

    /** The recitation kept that was begun at [at], and the mistakes as they were [before] it: for [settle]. */
    class Kept(val at: Long, val before: List<Mistake>)

    /** Keeps what [log] has of a recitation begun at [startedAt]; one of a word or two is none, and null. */
    suspend fun keep(log: ReciteLog, startedAt: Long, millis: Long): Kept? {
        if (log.words < LEAST_WORDS) return null
        val places = log.places()
        var before = emptyList<Mistake>()
        dao.keep(row(Recitation(startedAt, millis, log.words, log.passages(), places))) { kept ->
            before = kept.mapNotNull(::mistake)
            MistakeBook.after(before, places, startedAt, log::saidFromMemory).map(::row)
        }
        return Kept(startedAt, before)
    }

    /** A place recited again on its own is no recitation of its own: only what it changes in the mistakes is kept. */
    suspend fun keepAgain(log: ReciteLog, startedAt: Long) =
        dao.change { kept -> MistakeBook.after(kept.mapNotNull(::mistake), log.places(), startedAt, log::saidFromMemory).map(::row) }

    /** The reader says whether [place], noted in the recitation [of], was a [slip]; null takes that back (see [MistakeBook.settled]). */
    suspend fun settle(of: Kept, place: NotedPlace, slip: Boolean?) = dao.settle(
        at = of.at,
        places = { text ->
            val others = ReciteCodec.places(text).filter { it.item.firstWordId != place.item.firstWordId }
            ReciteCodec.places(if (slip == true) (others + place).sortedBy { it.item.firstWordId } else others)
        },
        change = { kept ->
            MistakeBook.settled(kept.mapNotNull(::mistake), of.before, place.item, of.at, slip).let { it.put?.let(::row) to it.gone?.let(::row) }
        }
    )

    suspend fun remove(mistake: Mistake) = dao.deleteMistakes(listOf(row(mistake)))

    suspend fun putBack(mistake: Mistake) = dao.putMistakes(listOf(row(mistake)))

    /** Takes [recitation] out, and with it the mistakes that no other one marked; returns those, for [putBack]. */
    suspend fun remove(recitation: Recitation): List<Mistake> {
        val own = dao.allMistakes().filter { it.firstAt == recitation.startedAt && it.lastAt == recitation.startedAt }
        dao.takeOut(recitation.id, own)
        return own.mapNotNull(::mistake)
    }

    suspend fun putBack(recitation: Recitation, mistakes: List<Mistake>) = dao.putBack(row(recitation), mistakes.map(::row))

    companion object {
        private const val LEAST_WORDS = 3

        fun create(context: Context) = RecitationsRepository(AppDatabase.getInstance(context).reciteDao())

        private fun recitation(r: RecitationEntity) =
            Recitation(r.startedAt, r.millis, r.words, ReciteCodec.passages(r.passages), ReciteCodec.places(r.places), r.id)

        private fun row(r: Recitation) =
            RecitationEntity(r.id, r.startedAt, r.millis, r.words, ReciteCodec.passages(r.passages), ReciteCodec.places(r.places))

        private fun mistake(m: ReciteMistakeEntity): Mistake? = ReviewKind.of(m.kind)?.let {
            Mistake(it, m.firstWordId, m.lastWordId, m.times, m.firstAt, m.lastAt, m.correctedAt, m.id)
        }

        private fun row(m: Mistake) =
            ReciteMistakeEntity(m.id, m.kind.code, m.firstWordId, m.lastWordId, m.times, m.firstAt, m.lastAt, m.correctedAt)
    }
}
