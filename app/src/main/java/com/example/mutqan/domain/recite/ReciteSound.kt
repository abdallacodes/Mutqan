package com.example.mutqan.domain.recite

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.delay
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/** The sound of a recitation, a tenth of a second at a time, as the listener takes it: 16 kHz, one channel. Never stored. */
object ReciteSound : Pieces<FloatArray> {
    const val RATE = 16_000
    private const val PIECE = RATE / 10
    private const val WAV_HEADER = 44
    private const val HUSH = 0.0006f

    /** Debug builds set it, to try the page with a recording (a 16 kHz mono 16-bit WAV) where there is no one to recite. */
    @Volatile var recording: File? = null

    override fun loud(piece: FloatArray): Float {
        var sum = 0f
        for (x in piece) sum += x * x
        return if (piece.isEmpty()) 0f else sqrt(sum / piece.size)
    }

    /** Never quite nothing: that is what no microphone gives. */
    override fun hush(piece: FloatArray) = FloatArray(piece.size) { (Random.nextFloat() - 0.5f) * HUSH }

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
    private var spoken = 0L
    private val latest = FloatArray(ROOM_PIECES) { Float.MAX_VALUE }
    private var next = 0

    /** For how long there was a voice beyond doubt, well over the room: a hum alone does not count, however long it goes on. */
    val spokenMs: Long get() = ms(spoken)

    /** How far the latest sound stands over the room, from 0 to 1 at the loudest: for a sign that moves with the voice. */
    var level = 0f
        private set

    fun hear(pcm: FloatArray): Heard.Time = hear(ReciteSound.loud(pcm), pcm.size)

    /** A piece of sound of [size] samples that is so [loud] on the average. */
    internal fun hear(loud: Float, size: Int): Heard.Time {
        loudest = maxOf(loudest * FORGET, loud)
        samples += size
        if (loud > LEAST && loud > loudest * SHARE) voiced += size
        latest[next] = loud
        next = (next + 1) % ROOM_PIECES
        val room = latest.min()
        val floor = maxOf(LEAST, room * ABOVE_ROOM)
        val speaks = loud > floor && loud > loudest * TRAIL_SHARE
        quiet = if (speaks) 0L else quiet + size
        if (loud > LEAST && loud > room * WELL_ABOVE_ROOM) spoken += size
        level = if (loud <= floor) 0f else ln(loud / floor) / ln(maxOf(loudest / floor, LEVELS))
        return Heard.Time(ms(samples), ms(voiced), ms(quiet))
    }

    private fun ms(samples: Long) = samples * 1000 / ReciteSound.RATE

    companion object {
        /**
         * The [pieces] from a second before the first voice in them. A reader who was silent while the listener was loading is
         * not to be told that nothing is heard; one who spoke loses nothing.
         */
        fun fromVoice(pieces: List<FloatArray>): List<FloatArray> {
            val meter = VoiceMeter()
            val first = pieces.indexOfFirst { meter.hear(it).quietMs == 0L }
            return pieces.drop(((if (first < 0) pieces.size else first) - BEFORE_VOICE).coerceAtLeast(0))
        }

        private const val BEFORE_VOICE = 10
        /**
         * Quieter than this is a still room. Android asks phones to give talking (60 dB) at about 0.0024, so a soft
         * recitation is well under that: at 0.002 it counted as silence, and words showed before they were finished.
         */
        private const val LEAST = 0.0003f
        private const val SHARE = 0.2f
        /** Per tenth of a second: by half in 140 seconds. */
        private const val FORGET = 0.9995f
        private const val TRAIL_SHARE = 0.1f
        /** The room is as loud as the quietest tenth of a second in 15 seconds, and never quite the same. */
        private const val ROOM_PIECES = 150
        private const val ABOVE_ROOM = 1.5f
        private const val WELL_ABOVE_ROOM = 3f
        /** The sign goes up to 20 dB over the room, or to the loudest of late when that is more. */
        private const val LEVELS = 10f
    }
}

/**
 * Tells others who recite or talk nearby from the reader, by how loud they are. They are further from the phone: someone two metres
 * away is 12 dB or more quieter, while of the words of good reciters hardly one in a hundred is quieter than usual by 10. Only while
 * the reader pauses can they be told apart. A reader who goes on in a low voice looks the same, so it is a hint and no more.
 */
object Nearby {
    /** Which of the pieces of sound, each so [loud], the reader pauses in; null when nobody else is heard there from piece [since] on. */
    fun pausesIn(loud: FloatArray, since: Int = 0): BooleanArray? {
        if (loud.size < ENOUGH) return null
        val usual = loud.sortedArray()[loud.size * 9 / 10]
        val least = usual * LEAST
        val pauses = BooleanArray(loud.size)
        var others = 0
        var from = 0
        while (from < loud.size) {
            var to = from
            // One piece alone that is a little louder does not end it.
            while (to < loud.size && (loud[to] < least || to > from && loud[to] < usual * OVER && loud.getOrElse(to + 1) { 0f } < least)) to++
            if (to - from >= PAUSE) for (i in from + TAIL until if (to == loud.size) to else to - BEFORE) {
                pauses[i] = true
                if (i >= since && loud[i] > STILL && loud[i] > usual * AUDIBLE) others++
            }
            from = maxOf(to, from + 1)
        }
        return if (others >= HEARD) pauses else null
    }

    /**
     * The piece of sound with which the reader begins again after the first breath from piece [since] on; null when there was none,
     * or it is not the reader who is heard since, or not for long enough to tell.
     */
    fun breathIn(loud: List<Float>, since: Int): Int? {
        if (loud.size < ENOUGH) return null
        val usual = loud.sorted()[loud.size * 9 / 10]
        var quiet = 0
        for (i in since until loud.size) {
            if (loud[i] < usual * BREATH) quiet++
            else if (quiet >= BREATH_PIECES) return i.takeIf { loud.drop(i).count { it >= usual * LEAST } >= OWN }
            else quiet = 0
        }
        return null
    }

    private const val ENOUGH = 20
    /** -14 dB: so quiet for so long is a breath, and not a letter that stops the voice. */
    private const val BREATH = 0.2f
    private const val BREATH_PIECES = 3
    private const val OWN = 10
    /** -10 dB and -7 dB. */
    private const val LEAST = 0.32f
    private const val OVER = 0.45f
    /** -26 dB: quieter than this it is the reader's own voice dying away, or the room. */
    private const val AUDIBLE = 0.05f
    private const val STILL = 0.0008f
    /** In pieces of a tenth of a second: a pause; the reader's own voice after a word and before the next; and what is enough of others. */
    private const val PAUSE = 5
    private const val TAIL = 1
    private const val BEFORE = 1
    private const val HEARD = 8
}
