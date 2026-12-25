package com.example.mutqan.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One recitation from memory that the app listened to. Nothing of the sound is in it.
 * passages, places: see [com.example.mutqan.domain.recite.ReciteCodec]
 */
@Entity(tableName = "recitations", indices = [Index("started_at")])
data class RecitationEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    val millis: Long,
    val words: Int,
    val passages: String,
    val places: String
)

/**
 * A place marked in one recitation or more, from word to word (the Mushaf's word ids).
 * kind: [com.example.mutqan.domain.recite.ReviewKind.code]
 * correctedAt: the later recitation that went over it without a mark; 0 = still open
 */
@Entity(tableName = "recite_mistakes", indices = [Index("first_word_id")])
data class ReciteMistakeEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val kind: Int,
    @ColumnInfo(name = "first_word_id") val firstWordId: Int,
    @ColumnInfo(name = "last_word_id") val lastWordId: Int,
    @ColumnInfo(defaultValue = "1") val times: Int = 1,
    @ColumnInfo(name = "first_at") val firstAt: Long,
    @ColumnInfo(name = "last_at") val lastAt: Long,
    @ColumnInfo(name = "corrected_at", defaultValue = "0") val correctedAt: Long = 0L
)
