package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun `the sign rests in a still room and in one that hums, and rises with the voice`() {
        hear(5, STILL)
        assertEquals(0f, meter.level, 0f)
        hear(1, 0.03f)
        assertEquals("the loudest of late", 1f, meter.level, 0.001f)
        hear(1, 0.003f)
        assertTrue("half as high", meter.level in 0.3f..0.7f)

        val loud = VoiceMeter()
        listOf(HUM, HUM * 1.2f, HUM * 0.9f, HUM * 1.1f).forEach { loud.hear(it, ReciteSound.RATE / 10) }
        assertEquals(0f, loud.level, 0f)
    }

    @Test
    fun `a hum is no voice, however long it goes on`() {
        hear(300, HUM)
        assertEquals(0, meter.spokenMs)
        hear(20, 0.03f)
        assertEquals(2_000, meter.spokenMs)
    }

    @Test
    fun `what was said while the listener was loading is kept, and a silence before it is not`() {
        fun piece(loud: Float) = FloatArray(1600) { if (it % 2 == 0) loud else -loud }
        val silence = List(40) { piece(STILL) }
        val hum = List(40) { piece(HUM * (1 + it % 3 / 10f)) }
        val voice = List(20) { piece(0.03f - it % 4 / 200f) }
        assertEquals("a second before the voice stays", 30, VoiceMeter.fromVoice(silence + voice).size)
        assertEquals(30, VoiceMeter.fromVoice(hum + voice).size)
        assertEquals("from the first moment on", voice, VoiceMeter.fromVoice(voice))
        assertEquals("only the last second", 10, VoiceMeter.fromVoice(silence).size)
        assertEquals(emptyList<FloatArray>(), VoiceMeter.fromVoice(emptyList()))
    }

    private companion object {
        const val STILL = 0.0001f
        const val HUM = 0.004f
    }
}
