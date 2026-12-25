package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceMeterTest {
    private val meter = VoiceMeter()

    /** So many tenths of a second as loud as [loud], where a voice at the usual distance is about 0.03. */
    private fun hear(tenths: Int, loud: Float) = (1..tenths).map { meter.hear(loud, ReciteSound.RATE / 10) }.last()

    @Test
    fun `a soft voice is a voice`() {
        hear(5, STILL)
        // 30 dB under the usual: someone reciting to themselves.
        val time = hear(20, 0.001f)
        assertEquals(2_000, time.voicedMs)
        assertEquals("a word is not over while it is being said", 0, time.quietMs)
        assertEquals(500, hear(5, STILL).quietMs)
    }

    private companion object {
        const val STILL = 0.0001f
    }
}
