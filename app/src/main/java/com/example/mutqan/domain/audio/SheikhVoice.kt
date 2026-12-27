package com.example.mutqan.domain.audio

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import com.example.mutqan.domain.recite.WordIds
import com.example.mutqan.quran.AyahIndex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * The voice of the sheikh who listens to a recitation: that of [reciter], who says some words, once. It has a player of its
 * own, so that nothing changes in what the reader listens to otherwise ([RecitationPlayer]); the recordings are the same.
 */
@OptIn(UnstableApi::class)
class SheikhVoice(context: Context, private val reciter: Reciter, ids: WordIds, private val index: AyahIndex) {
    private val app = context.applicationContext
    private val sources = RecitationSources(app)
    private val downloads = RecitationDownloads.get(app)
    private val times = WordTimes.of(app, reciter, ids)
    private var player: ExoPlayer? = null

    /** He can only recite whole verses. */
    val wholeVerses: Boolean get() = times == null

    /** The phone is so quiet that he would not be heard. */
    val isMuted: Boolean get() = app.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    /** Has the recordings of [verses] on the device before they are needed. Returns whether they can be had. */
    suspend fun fetch(verses: List<Int>): Boolean = withContext(Dispatchers.IO) {
        val cache = RecitationPlayer.cacheSource(app)
        verses.all { verse ->
            coroutineContext.ensureActive()
            val surah = index.surahOf(verse)
            val ayah = index.ayahOf(verse)
            if (downloads.fileFor(reciter, surah, ayah) != null) return@all true
            val clip = sources.clip(reciter, surah, ayah) ?: return@all false
            // Of a surah in one file only the beginning, to see that it is there.
            val length = if (clip.endMs == AudioClip.WHOLE) C.LENGTH_UNSET.toLong() else TRIED_BYTES
            try {
                CacheWriter(cache.createDataSource(), DataSpec(Uri.parse(clip.url), 0, length), null, null).cache()
                true
            } catch (e: IOException) {
                Log.i(TAG, "no recording of $surah:$ayah", e)
                false
            }
        }
    }

    /** Recites [words] to the end. Returns false when it could not be. */
    suspend fun recite(words: IntRange, ids: WordIds): Boolean = withContext(Dispatchers.Main) {
        val parts = times?.parts(words) ?: (ids.ayahOf(words.first)..ids.ayahOf(words.last)).map { VersePart(it) }
        val items = parts.map { itemOf(it) ?: return@withContext false }
        val exo = player ?: build().also { player = it }
        val over = CompletableDeferred<Boolean>()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) over.complete(true)
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "could not be recited", error)
                over.complete(false)
            }
        }
        exo.addListener(listener)
        try {
            exo.volume = if (parts.first().fromMs > 0) 0f else 1f
            exo.setMediaItems(items)
            exo.prepare()
            exo.play()
            var heardAt = SystemClock.elapsedRealtime()
            while (!over.isCompleted) {
                // Words cut out of a verse begin and end softly.
                val now = exo.currentPosition
                val before = if (exo.currentMediaItemIndex == 0 && parts.first().fromMs > 0) now else FADE_MS
                val left = if (exo.currentMediaItemIndex == parts.lastIndex && parts.last().toMs != null && exo.duration > 0) exo.duration - now else FADE_MS
                exo.volume = (minOf(before, left).toFloat() / FADE_MS).coerceIn(0f, 1f)
                if (exo.isPlaying) heardAt = SystemClock.elapsedRealtime()
                else if (SystemClock.elapsedRealtime() - heardAt > STALLED_MS) over.complete(false)
                delay(STEP_MS)
            }
            over.await()
        } finally {
            exo.removeListener(listener)
            exo.stop()
            exo.clearMediaItems()
        }
    }

    /** On the main thread. */
    fun release() {
        player?.release()
        player = null
    }

    private fun itemOf(part: VersePart): MediaItem? {
        val surah = index.surahOf(part.ayahId)
        val ayah = index.ayahOf(part.ayahId)
        val clip = sources.clip(reciter, surah, ayah) ?: return null
        val uri = downloads.fileFor(reciter, surah, ayah)?.let { Uri.fromFile(it) } ?: Uri.parse(clip.url)
        val window = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.startMs + part.fromMs)
        val end = part.toMs ?: clip.endMs.takeIf { it >= 0 }
        if (end != null) window.setEndPositionMs(end)
        return MediaItem.Builder().setUri(uri).setClippingConfiguration(window.build()).build()
    }

    private fun build(): ExoPlayer = ExoPlayer.Builder(app)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                DefaultDataSource.Factory(app, RecitationPlayer.cacheSource(app)),
                // To the word: by the header of an MP3 file alone a place in it is found only to about a second.
                DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
            )
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
            true
        )
        .build()

    private companion object {
        const val TAG = "Sheikh"
        const val FADE_MS = 100L
        const val STEP_MS = 20L
        /** Silent for so long, the recording does not come. */
        const val STALLED_MS = 8_000L
        const val TRIED_BYTES = 64L * 1024
    }
}
