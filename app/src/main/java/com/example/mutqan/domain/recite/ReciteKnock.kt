package com.example.mutqan.domain.recite

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.example.mutqan.R

/**
 * Two soft knocks on wood at a place to look at again (made by `scripts/make_game_sounds.py`), for a phone that stands before
 * the reader, where its buzz is not felt. They go by the media volume: a phone set to silent still knocks, since the reader
 * turned this on for reciting.
 *
 * The microphone hears them too, and that does little harm: of 310 knocks mixed into good recitation, as loud as the voice
 * and louder, two led to a mark.
 */
object ReciteKnock {
    private var pool: SoundPool? = null
    private var sound = 0
    private var ready = false
    /** Asked for before it was loaded. */
    private var waiting = false

    /** Loads the sound, so that the first knock comes in time. */
    @Synchronized
    fun load(context: Context) {
        if (pool != null) return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val new = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(attributes).build()
        new.setOnLoadCompleteListener { _, _, status -> loaded(status == 0) }
        pool = new
        sound = new.load(context.applicationContext, R.raw.recite_knock, 1)
    }

    @Synchronized
    fun knock(context: Context) {
        load(context)
        if (ready) play() else waiting = true
    }

    @Synchronized
    fun release() {
        pool?.release()
        pool = null
        ready = false
        waiting = false
    }

    @Synchronized
    private fun loaded(well: Boolean) {
        ready = well
        if (well && waiting) play()
        waiting = false
    }

    private fun play() { pool?.play(sound, 1f, 1f, 1, 0, 1f) }
}
