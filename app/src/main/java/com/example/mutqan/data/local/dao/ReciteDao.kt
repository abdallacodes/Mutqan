package com.example.mutqan.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.mutqan.data.local.entity.RecitationEntity
import com.example.mutqan.data.local.entity.ReciteMistakeEntity
import kotlinx.coroutines.flow.Flow

/** Recitations listened to, and the mistakes kept from them. */
@Dao
abstract class ReciteDao {

    @Query("SELECT * FROM recitations ORDER BY started_at DESC")
    abstract fun observeRecitations(): Flow<List<RecitationEntity>>

    @Query("SELECT * FROM recite_mistakes ORDER BY first_word_id")
    abstract fun observeMistakes(): Flow<List<ReciteMistakeEntity>>

    @Query("SELECT * FROM recitations ORDER BY started_at")
    abstract suspend fun allRecitations(): List<RecitationEntity>

    @Query("SELECT * FROM recite_mistakes ORDER BY first_word_id")
    abstract suspend fun allMistakes(): List<ReciteMistakeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putRecitations(rows: List<RecitationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putMistakes(rows: List<ReciteMistakeEntity>)

    @Delete
    abstract suspend fun deleteMistakes(rows: List<ReciteMistakeEntity>)

    @Query("DELETE FROM recitations WHERE id = :id")
    abstract suspend fun deleteRecitation(id: Int)

    @Query("DELETE FROM recitations")
    abstract suspend fun deleteAllRecitations()

    @Query("DELETE FROM recite_mistakes")
    abstract suspend fun deleteAllMistakes()

    /** Keeps [recitation] and what it changes in the mistakes, both or neither. */
    @Transaction
    open suspend fun keep(recitation: RecitationEntity, change: (List<ReciteMistakeEntity>) -> List<ReciteMistakeEntity>) {
        putRecitations(listOf(recitation))
        putMistakes(change(allMistakes()))
    }

    @Query("SELECT * FROM recitations WHERE started_at = :at LIMIT 1")
    abstract suspend fun recitationBegunAt(at: Long): RecitationEntity?

    @Transaction
    open suspend fun change(change: (List<ReciteMistakeEntity>) -> List<ReciteMistakeEntity>) = putMistakes(change(allMistakes()))

    /** Changes the [places] of the recitation begun at [at], and the one mistake to keep or take out with it, both or neither. */
    @Transaction
    open suspend fun settle(
        at: Long,
        places: (String) -> String,
        change: (List<ReciteMistakeEntity>) -> Pair<ReciteMistakeEntity?, ReciteMistakeEntity?>
    ) {
        recitationBegunAt(at)?.let { putRecitations(listOf(it.copy(places = places(it.places)))) }
        val (put, gone) = change(allMistakes())
        put?.let { putMistakes(listOf(it)) }
        gone?.let { deleteMistakes(listOf(it)) }
    }

    /** Takes a recitation out with [mistakes], those known from it alone. */
    @Transaction
    open suspend fun takeOut(recitation: Int, mistakes: List<ReciteMistakeEntity>) {
        deleteRecitation(recitation)
        deleteMistakes(mistakes)
    }

    @Transaction
    open suspend fun putBack(recitation: RecitationEntity, mistakes: List<ReciteMistakeEntity>) {
        putRecitations(listOf(recitation))
        putMistakes(mistakes)
    }
}
