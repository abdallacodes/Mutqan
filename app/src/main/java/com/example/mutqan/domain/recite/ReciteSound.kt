package com.example.mutqan.domain.recite

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.delay
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** The sound of a recitation, a tenth of a second at a time, as the listener takes it: 16 kHz, one channel. Never stored. */
object ReciteSound {
    const val RATE = 16_000
    private const val PIECE = RATE / 10
    private const val WAV_HEADER = 44

    /** Debug builds set it, to try the page with a recording (a 16 kHz mono 16-bit WAV) where there is no one to recite. */
    @Volatile var recording: File? = null

    /** Gives the sound to [send] until [on] is false. It blocks the thread it is called on. */
    suspend fun listen(on: () -> Boolean, send: (FloatArray) -> Unit) {
        recording?.let { return play(it, on, send) }
        microphone(on, send)
    }

    @SuppressLint("MissingPermission") // The page asks for it before it starts.
    private fun microphone(on: () -> Boolean, send: (FloatArray) -> Unit) {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // The source made for speech recognition: no echo cancelling or levelling, which would change the sounds.
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(least, RATE)
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone could not be opened" }
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "The microphone is in use" }
            val pcm = ShortArray(PIECE)
            while (on()) {
                val n = record.read(pcm, 0, pcm.size)
                check(n >= 0) { "The microphone stopped ($n)" }
                if (n > 0) send(FloatArray(n) { pcm[it] / 32768f })
            }
            record.stop()
        } finally {
            record.release()
        }
    }

    private suspend fun play(file: File, on: () -> Boolean, send: (FloatArray) -> Unit) {
        val bytes = file.readBytes()
        val pcm = ByteBuffer.wrap(bytes, WAV_HEADER, bytes.size - WAV_HEADER).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (on()) {
            val n = minOf(PIECE, pcm.remaining())
            send(FloatArray(PIECE) { if (it < n) pcm.get() / 32768f else 0f })
            delay(100)
        }
    }
}

/**
 * How much of the sound held the reader's voice: what is not far quieter than the loudest of late. The loudest is forgotten
 * slowly, so that a room's own noise is not taken for a voice while the reader is thinking.
 *
 * It also tells how long the voice has been silent. There a voice that trails off at the end of a long madd still counts, and
 * a noisy room does not: silence is what is hardly louder than the quietest moment of the last seconds.
 */
class VoiceMeter {
    private var samples = 0L
    private var voiced = 0L
    private var loudest = 0f
    private var quiet = 0L
    private val latest = FloatArray(ROOM_PIECES) { Float.MAX_VALUE }
    private var next = 0

    fun hear(pcm: FloatArray): Heard.Time {
        var sum = 0f
        for (x in pcm) sum += x * x
        return hear(if (pcm.isEmpty()) 0f else sqrt(sum / pcm.size), pcm.size)
    }

    /** A piece of sound of [size] samples that is so [loud] on the average. */
    internal fun hear(loud: Float, size: Int): Heard.Time {
        loudest = maxOf(loudest * FORGET, loud)
        samples += size
        if (loud > LEAST && loud > loudest * SHARE) voiced += size
        latest[next] = loud
        next = (next + 1) % ROOM_PIECES
        val speaks = loud > LEAST && loud > loudest * TRAIL_SHARE && loud > latest.min() * ABOVE_ROOM
        quiet = if (speaks) 0L else quiet + size
        return Heard.Time(ms(samples), ms(voiced), ms(quiet))
    }

    private fun ms(samples: Long) = samples * 1000 / ReciteSound.RATE

    private companion object {
        /**
         * Quieter than this is a still room. Android asks phones to give talking (60 dB) at about 0.0024, so a soft
         * recitation is well under that: at 0.002 it counted as silence, and words showed before they were finished.
         */
        const val LEAST = 0.0003f
        const val SHARE = 0.2f
        /** Per tenth of a second: by half in 140 seconds. */
        const val FORGET = 0.9995f
        const val TRAIL_SHARE = 0.1f
        /** The room is as loud as the quietest tenth of a second in 15 seconds, and never quite the same. */
        const val ROOM_PIECES = 150
        const val ABOVE_ROOM = 1.5f
    }
}
