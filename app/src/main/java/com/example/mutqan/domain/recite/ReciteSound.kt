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
 */
class VoiceMeter {
    private var samples = 0L
    private var voiced = 0L
    private var loudest = 0f

    fun hear(pcm: FloatArray): Heard.Time {
        var sum = 0f
        for (x in pcm) sum += x * x
        val loud = if (pcm.isEmpty()) 0f else sqrt(sum / pcm.size)
        loudest = maxOf(loudest * FORGET, loud)
        samples += pcm.size
        if (loud > LEAST && loud > loudest * SHARE) voiced += pcm.size
        return Heard.Time(samples * 1000 / ReciteSound.RATE, voiced * 1000 / ReciteSound.RATE)
    }

    private companion object {
        /** Quieter than this is a still room. */
        const val LEAST = 0.002f
        const val SHARE = 0.2f
        /** Per tenth of a second: by half in 140 seconds. */
        const val FORGET = 0.9995f
    }
}
