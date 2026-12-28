package com.example.mutqan.domain.recite

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A sheikh and a reader, with a listener who hears [Sound]s as the real one hears a voice. */
class LessonTest {
    // Two surahs of ten verses of ten words, each with its number after it: verse n begins with the word 11 * (n - 1) + 1.
    private val ids = WordIds(IntArray(21) { if (it == 0) 0 else if (it <= 10) 1 else 2 }, IntArray(22) { if (it == 0) 0 else 11 * (it - 1) + 1 })

    /** A tenth of a second. [word]: the word that begins in it, 0 for none; [voice]: whether anything is said, and how [loud]. */
    private data class Sound(val word: Int = 0, val voice: Boolean = true, val loud: Float = if (voice) 0.1f else 0f)

    private object Sounds : Pieces<Sound> {
        override fun loud(piece: Sound) = piece.loud
        override fun hush(piece: Sound) = Sound(voice = false)
    }

    /**
     * Says of a word left out that it is so once the second after it is heard; of one [misheard] too. When a word is said again after
     * the word [losesAt], it hears no more of them than that the next one is not right.
     */
    private inner class Listener(private val misheard: Set<Int>, private val name: Int, private val losesAt: Int = 0) : Ear<Sound> {
        private var first = 0
        private var last = 0
        private var missed = 0
        private var lost = false

        override suspend fun hear(piece: Sound): List<Heard> {
            val word = piece.word
            if (losesAt != 0 && last == losesAt && word in 1..losesAt) lost = true
            if (lost) return if (word <= losesAt + 1) emptyList() else listOf(Heard.Doubt("$name/lost", ReviewKind.OTHER, at(losesAt + 1), sure = true, over = false))
            if (word == 0 || word in misheard) return emptyList()
            val out = ArrayList<Heard>()
            if (last == 0 || word != ids.after(last)) {
                if (last != 0 && word > last && ids.count(last + 1 until word) <= 3) missed = ids.after(last)
                first = word
            } else if (missed != 0) {
                out += Heard.Doubt("$name/$missed", ReviewKind.MISSED, at(missed), sure = true, over = false)
                missed = 0
            }
            last = word
            return listOf(Heard.Place(at(first), at(word))) + out
        }

        override suspend fun end(): List<Heard> = emptyList()
        override suspend fun close() = Unit
    }

    private fun at(word: Int): WordAt = ids.ayahOf(word).let { ayah -> WordAt(if (ayah <= 10) 1 else 2, (ayah - 1) % 10 + 1, word - ids.firstOf(ayah) + 1) }

    /** [misheard]: words that the first listening does not hear though they are said; [losesAt]: it loses who says these again. */
    private inner class Reader(misheard: Set<Int> = emptySet(), losesAt: Int = 0) {
        private val sheikh = Sheikh(ids, stops = { false })
        val log = ReciteLog(ids)
        private var ears = 1
        private val lesson = Lesson(ids, sheikh, ReciteTake(ids, stays = true), Listener(misheard, 0, losesAt), { Listener(emptySet(), ears++) }, log, Sounds)
        private var ms = 0L
        private var voiced = 0L
        private var quiet = 0L
        /** He recites: until the reader does something else nothing is heard. */
        private var deaf = false
        val acts = ArrayList<Sheikh.Act>()
        val take: ReciteTake get() = lesson.take
        val place: Int get() = sheikh.place

        private fun hear(piece: Sound) {
            if (deaf) return
            ms += 100
            if (piece.voice) voiced += 100
            quiet = if (piece.voice) 0 else quiet + 100
            runBlocking { lesson.hear(piece, Heard.Time(ms, voiced, quiet)) }?.let {
                acts += it
                deaf = it is Sheikh.Recite
            }
        }

        /** Says [words], half a second each, without their numbers. */
        fun say(words: Iterable<Int>) = apply {
            deaf = false
            for (word in words) if (!ids.isMarker(word)) repeat(5) { hear(Sound(if (it == 0) word else 0)) }
        }

        /** A voice in which no word is heard: the end of a long one, or a hum. */
        fun drawl(seconds: Double) = apply {
            deaf = false
            repeat((seconds * 10).toInt()) { hear(Sound()) }
        }

        /** Somebody else says [words], farther from the phone, while the reader pauses. Nobody begins at once when another ends. */
        fun others(words: Iterable<Int>) = apply {
            deaf = false
            for (word in words) repeat(5) { hear(Sound(if (it == 2) word else 0, loud = 0.02f)) }
        }

        fun hush(seconds: Double) = apply {
            deaf = false
            repeat((seconds * 10).toInt()) { hear(Sound(voice = false)) }
        }

        fun end() = apply { runBlocking { lesson.end() } }
    }

    private fun knock(word: Int) = Sheikh.Knock(1, again = word)

    @Test
    fun `he says nothing to one who recites well, also over a pause and into the next surah`() {
        val reader = Reader().say(1..50).hush(3.0).say(51..140).end()
        assertEquals(emptyList<Any>(), reader.acts)
        assertEquals(140, reader.take.at)
        assertTrue(reader.take.read.containsAll((1..140).toList()))
        assertEquals(emptyList<Any>(), reader.log.places())
    }

    @Test
    fun `he knocks at a word left out and it is due again, and once it is said the reader goes on`() {
        val reader = Reader().say(1..15).say(17..18)
        assertEquals(listOf(knock(16)), reader.acts)
        assertEquals(16, reader.take.due)
        assertFalse(17 in reader.take.read)
        reader.hush(1.0).say(14..40).end()
        assertEquals(1, reader.acts.size)
        assertEquals(0, reader.place)
        assertEquals(40, reader.take.at)
        assertEquals("it stays in the history as one put right", listOf(true), reader.log.places().map { it.putRight })
    }

    @Test
    fun `after two tries he recites, and what is said after him is not from memory`() {
        val reader = Reader().say(1..15).say(17..18)
        repeat(2) { reader.hush(1.0).say(14..15).say(17..18) }
        assertEquals(listOf(knock(16), knock(16), Sheikh.Recite(12..21, due = 16)), reader.acts)
        reader.say(16..40).end()
        assertEquals(3, reader.acts.size)
        assertEquals(40, reader.take.at)
        assertEquals("he had to be told it", listOf(16 to false), reader.log.places().map { it.item.firstWordId to it.putRight })
        assertTrue(reader.log.isHelped)
        assertFalse(reader.log.saidFromMemory(16))
        assertTrue(reader.log.saidFromMemory(15))
    }

    @Test
    fun `after he has recited they may repeat it all, or go on after him`() {
        fun told() = Reader().say(1..15).hush(9.0).also { assertEquals(Sheikh.Recite(12..21, due = 16), it.acts.last()) }
        for (from in listOf(12, 16, 17, 18, 23)) {
            val reader = told().say(from..40).end()
            assertEquals("from $from", 2, reader.acts.size)
            assertEquals("from $from", 40, reader.take.at)
        }
    }

    @Test
    fun `one who falls silent is told, and that is kept as a word they asked for`() {
        val reader = Reader().say(1..15).hush(4.5)
        assertEquals(listOf<Sheikh.Act>(Sheikh.Knock(1)), reader.acts)
        assertEquals(16, reader.place)
        reader.hush(4.0).say(16..30).end()
        assertEquals(listOf(ReviewKind.PROMPTED to 16), reader.log.places().map { it.item.kind to it.item.firstWordId })
    }

    @Test
    fun `at one who leaves out half a verse he knocks once, and the place does not move`() {
        for (on in listOf(20, 23, 30)) {
            val reader = Reader().say(1..15).say(on..on + 5)
            assertEquals("from $on", listOf(knock(16)), reader.acts)
            assertEquals("from $on", 15, reader.take.at)
            assertEquals("from $on", 16, reader.place)
            assertFalse("nothing there is shown", on in reader.take.read)
            reader.hush(1.0).say(12..50).end()
            assertEquals("from $on", 1, reader.acts.size)
            assertEquals("from $on", 50, reader.take.at)
        }
    }

    @Test
    fun `after a knock they may begin as far back as they like, with a pause or without`() {
        for (from in listOf(48, 47, 45, 40, 34, 23, 12)) for (pause in listOf(0.0, 0.3, 1.0)) {
            val reader = Reader().say(1..48).say(50..51)
            assertEquals(listOf(knock(49)), reader.acts)
            reader.hush(pause).say(from..80).end()
            assertEquals("from $from after $pause", listOf(knock(49)), reader.acts)
            assertEquals("from $from after $pause", 80, reader.take.at)
            assertTrue("from $from after $pause", 49 in reader.take.read)
            assertEquals("from $from after $pause", listOf(49 to true), reader.log.places().map { it.item.firstWordId to it.putRight })
        }
    }

    @Test
    fun `one who still ends a long word after a knock is given the time for it`() {
        val reader = Reader().say(1..15).say(17..18).drawl(4.5).say(13..40).end()
        assertEquals(listOf(knock(16)), reader.acts)
        assertEquals(40, reader.take.at)
        assertTrue(16 in reader.take.read)
    }

    @Test
    fun `at one who goes back by themselves he does not knock`() {
        val reader = Reader().say(1..15).say(17..17).say(12..40).end()
        assertEquals(emptyList<Any>(), reader.acts.filter { it !is Sheikh.Let })
        assertEquals(40, reader.take.at)
        assertTrue(16 in reader.take.read)
        assertEquals(listOf(16 to true), reader.log.places().map { it.item.firstWordId to it.putRight })
    }

    @Test
    fun `one who repeats verses is followed there, and nothing is held against them`() {
        val reader = Reader().say(1..40).say(12..20)
        assertEquals(20, reader.take.here.takeIf { it != 0 } ?: reader.take.at)
        assertTrue("all stays shown", reader.take.read.containsAll((1..40).toList()))
        reader.say(21..60).end()
        assertEquals(emptyList<Any>(), reader.acts)
        assertEquals(60, reader.take.at)
        assertEquals(emptyList<Any>(), reader.log.places())
    }

    @Test
    fun `the last of his own voice does not move the place`() {
        val told = Reader().say(1..15).hush(9.0)
        assertEquals(Sheikh.Recite(12..21, due = 16), told.acts.last())
        told.say(listOf(21)).hush(1.0)
        assertEquals(15, told.take.at)
        assertEquals(16, told.take.due)
        told.say(16..40).end()
        assertEquals(2, told.acts.size)
        assertEquals(40, told.take.at)
    }

    @Test
    fun `at one who goes on elsewhere he knocks three times and stays where they were`() {
        val reader = Reader().say(1..15).say(89..98)
        assertEquals(Sheikh.Knock(Sheikh.AWAY, again = 16), reader.acts.first())
        assertEquals(15, reader.take.at)
        assertEquals(89, reader.take.strayedTo)
        reader.hush(1.0).say(14..40).end()
        assertEquals(reader.acts.toString(), 1, reader.acts.size)
        assertEquals(40, reader.take.at)
        assertFalse("nothing of the other place counts", 89 in reader.take.read)
    }

    @Test
    fun `one who reads on over his knock is listened to once more, and let go when they had said it`() {
        val reader = Reader(misheard = setOf(16)).say(1..60).end()
        assertEquals(listOf(knock(16)), reader.acts)
        assertEquals(60, reader.take.at)
        assertTrue(16 in reader.take.read)
        assertEquals("nor is it kept", emptyList<Any>(), reader.log.places())
    }

    @Test
    fun `one who reads on without the word is not let go`() {
        val reader = Reader().say(1..15).say(17..40)
        assertEquals(listOf(knock(16), knock(16)), reader.acts.take(2))
        assertEquals(Sheikh.Recite(12..21, due = 16), reader.acts[2])
    }

    @Test
    fun `a place never said is kept as a mistake`() {
        val reader = Reader().say(1..15).say(17..18).end()
        assertEquals(listOf(16 to false), reader.log.places().map { it.item.firstWordId to it.putRight })
    }

    @Test
    fun `after a word was recited twice he leaves it, and the reader goes on without it`() {
        val reader = Reader().say(1..15).say(17..18)
        repeat(8) { reader.hush(1.0).say(14..15).say(17..18) }
        assertEquals(reader.acts.toString(), 2, reader.acts.count { it is Sheikh.Recite })
        reader.say(19..40).end()
        assertEquals(40, reader.take.at)
    }

    @Test
    fun `what others say while the reader pauses is not held against the reader`() {
        val reader = Reader().say(1..15).others(89..95).say(16..40).end()
        assertEquals(emptyList<Any>(), reader.acts)
        assertEquals(40, reader.take.at)
        assertFalse(89 in reader.take.read)
        assertEquals(emptyList<Any>(), reader.log.places())
    }

    @Test
    fun `a mistake after others were heard is still one`() {
        val murmur = List(5) { 0 }
        val reader = Reader().say(1..15).others(murmur).say(17..18)
        assertEquals(listOf(knock(16)), reader.acts)
        assertEquals(16, reader.take.due)
    }

    @Test
    fun `who says the last words again after a breath is found when the listener has lost them`() {
        for (from in listOf(15, 14)) {
            val reader = Reader(losesAt = 15).say(1..15).hush(0.5).say(from..40).end()
            assertEquals("from $from", emptyList<Any>(), reader.acts)
            assertEquals("from $from", 40, reader.take.at)
            assertEquals("from $from", emptyList<Any>(), reader.log.places())
        }
    }

    @Test
    fun `a word left out after a breath is still one`() {
        val reader = Reader().say(1..15).hush(0.5).say(14..15).say(17..18)
        assertEquals(listOf(knock(16)), reader.acts)
        assertEquals(listOf(16), reader.log.places().map { it.item.firstWordId })
    }
}
