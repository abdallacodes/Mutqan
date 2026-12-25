package com.example.mutqan.domain.recite

/** How well the reader is heard. A page on which nothing appears does not say whether it is deaf or only lost. */
enum class Hearing {
    FINE,
    /** No voice since the start. */
    NO_VOICE,
    /** A voice, and for long no new word of the Quran in it. */
    NO_PLACE
}

/** Follows how well the reader is heard, through one recitation. */
class HearingWatch {
    private var at = 0
    private var spokenThen = 0L

    /** After [ms] of listening with a clear voice in [spokenMs] of it, [at] is the word reached, 0 before any. */
    fun hear(ms: Long, spokenMs: Long, at: Int): Hearing {
        if (at != this.at) {
            this.at = at
            spokenThen = spokenMs
        }
        return when {
            spokenMs - spokenThen >= if (at == 0) PATIENCE_MS else LATER_PATIENCE_MS -> Hearing.NO_PLACE
            at == 0 && ms >= PATIENCE_MS && spokenMs < A_WORD_MS -> Hearing.NO_VOICE
            else -> Hearing.FINE
        }
    }

    private companion object {
        /** In 363 recordings of one verse no first word took so much voice. Of 14 learners who were not followed at all, 10 went on for longer. */
        const val PATIENCE_MS = 8_000L
        /** Later a slow reader needs more, for a long madd or a verse said over: good reciters passed this twice in 77 minutes. */
        const val LATER_PATIENCE_MS = 12_000L
        /** Less voice than this is a cough or a chair. */
        const val A_WORD_MS = 300L
    }
}
