package com.example.mutqan.domain.recite

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.annotation.RawRes
import com.example.mutqan.R

/**
 * Knocks on wood while the reader recites (made by `scripts/make_game_sounds.py`), for a phone that stands before them, where its
 * buzz is not felt. They go by the media volume: a phone set to silent still knocks, since the reader turned this on for
 * reciting.
 *
 * The microphone hears them too, and that does little harm: of 310 knocks mixed into good recitation, as loud as the voice
 * and louder, two led to a mark.
 */
object ReciteKnock {
    /** [SOFT]: two soft ones at a place to look at again. A [Sheikh] knocks firmly, [ONCE] at a word and [THRICE] when the reader has gone on elsewhere. */
    enum class Kind(@RawRes val file: Int) { SOFT(R.raw.recite_knock), ONCE(R.raw.sheikh_knock), THRICE(R.raw.sheikh_knocks) }

    private var pool: SoundPool? = null
    private val sounds = HashMap<Kind, Int>()
    private val ready = HashSet<Int>()
    /** Asked for before it was loaded. */
    private var waiting: Kind? = null

    /** Loads the sounds, so that the first knock comes in time. */
    @Synchronized
    fun load(context: Context) {
        if (pool != null) return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val new = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(attributes).build()
        new.setOnLoadCompleteListener { _, sound, status -> if (status == 0) loaded(sound) }
        pool = new
        for (kind in Kind.entries) sounds[kind] = new.load(context.applicationContext, kind.file, 1)
    }

    @Synchronized
    fun knock(context: Context, kind: Kind = Kind.SOFT) {
        load(context)
        if (sounds[kind] in ready) play(kind) else waiting = kind
    }

    @Synchronized
    fun release() {
        pool?.release()
        pool = null
        sounds.clear()
        ready.clear()
        waiting = null
    }

    @Synchronized
    private fun loaded(sound: Int) {
        ready += sound
        val kind = waiting ?: return
        if (sounds[kind] != sound) return
        play(kind)
        waiting = null
    }

    private fun play(kind: Kind) { sounds[kind]?.let { pool?.play(it, 1f, 1f, 1, 0, 1f) } }
}
