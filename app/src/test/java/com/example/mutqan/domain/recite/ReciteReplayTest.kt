package com.example.mutqan.domain.recite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

/**
 * What readers would have been told, had the phone listened to them. The listener was given real recitations once, and its
 * reports are kept in `resources/recite` (see the README there): words, times and how loud it was, no sound. Here they go
 * through the page's own rules, so a changed rule shows what it costs and what it gains before it reaches a phone.
 *
 * The bounds are what the rules reach now. Lower them with a rule that does better; one that does worse needs a good reason.
 */
class ReciteReplayTest {
    /** [at]: where the fault was planted, and [faultMs] when; in a closing, the verse not begun and when the closing words are said. */
    private class Session(val kind: String, val at: WordAt, val faultMs: Long, val steps: List<Step>)

    /** What the listener reported on hearing a tenth of a second, and how [loud] that was; null once the recitation has ended. */
    private class Step(val heard: List<Heard>, val loud: Float?)

    /** What was [tinted], and what the phone buzzed at ([told]), and when; [kept]: what is in the history afterwards. */
    private class Outcome(
        val session: Session,
        val tinted: List<Pair<Long, ReviewItem>>,
        val told: List<Pair<Long, ReviewItem>>,
        val kept: List<NotedPlace>,
        val take: ReciteTake
    )

    @Test
    fun `a faultless recitation is seldom taken for a mistake`() {
        val whole = replay("whole-surahs")
        val minutes = whole.sumOf { it.session.steps.size } / 600
        val tinted = whole.sumOf { it.tinted.size }
        val told = whole.sumOf { it.told.size }
        val kept = whole.sumOf { it.kept.size }
        val shown = whole.sumOf { it.take.wordsRead }
        val said = whole.sumOf { words[it.session.at.surah - 1].sum() }
        println("Faultless, $minutes minutes: tinted $tinted, told $told, kept $kept, shown $shown of $said words")
        assertTrue("$tinted places tinted", tinted <= 33)
        assertTrue("told of $told mistakes", told <= 8)
        assertTrue("$kept mistakes kept", kept <= 7)
        assertTrue("$shown of $said words shown", shown >= said * 0.99)

        // Said over, begun again, or stopped to think: no fault either.
        val short = replay("short-sessions").filter { it.session.kind in listOf("clean", "again", "restart", "think") }
        val inShort = short.sumOf { it.told.size }
        println("Faultless, ${short.size} short ones: told $inShort")
        assertTrue("told of $inShort mistakes in short recitations", inShort <= 2)
    }

    @Test
    fun `a fault is noticed`() {
        val faults = replay("short-sessions").filter { it.session.kind in FAULTS }
        fun at(o: Outcome, marks: List<Pair<Long, ReviewItem>>) = marks.firstOrNull { (_, item) -> item.isAt(o.session) }
        val tinted = faults.filter { at(it, it.tinted) != null }
        val told = faults.mapNotNull { o -> at(o, o.told)?.let { o to it.first - o.session.faultMs } }
        val kept = faults.count { o -> o.kept.any { it.item.isAt(o.session) } }
        for (kind in FAULTS.keys) {
            println("$kind: told ${told.count { it.first.session.kind == kind }} of ${faults.count { it.session.kind == kind }}")
        }
        val after = told.map { it.second }.sorted()[told.size / 2]
        println("Faults: tinted ${tinted.size} of ${faults.size}, told ${told.size}, half of them within $after ms, kept $kept")
        assertEquals(96, faults.size)
        assertTrue("${tinted.size} faults tinted", tinted.size >= 73)
        assertTrue("told of ${told.size} faults", told.size >= 60)
        assertTrue("$kept faults kept", kept >= 65)
        assertTrue("half of them only after $after ms", after <= 2_850)
    }

    @Test
    fun `a verse's last word left out, or another said, is told as the reader goes on`() {
        val by = lastWords()
        fun told(kind: String) = by.getValue(kind).count { o -> o.told.any { o.session.word in it.second } }
        val omitted = told("omit-on")
        val wrong = told("wrong-on")
        val good = listOf("good-on", "good-stop").sumOf(::told)
        println("Last words, reading on: told $omitted left out and $wrong wrong of 24 each, $good right ones of 48")
        assertTrue("told of $omitted left out", omitted >= 23)
        assertTrue("told of $wrong wrong", wrong >= 24)
        assertEquals(0, good)
    }

    @Test
    fun `who stops after a verse's last word was left out, or another said, is told or asked`() {
        val by = lastWords()
        fun marked(kind: String) = by.getValue(kind).count { o -> (o.told.map { it.second } + o.take.review).any { o.session.word in it } }
        val omitted = marked("omit-stop")
        val wrong = marked("wrong-stop")
        println("Last words, stopping: told or asked $omitted left out and $wrong wrong of 24 each")
        assertTrue("$omitted left out marked", omitted >= 23)
        assertTrue("$wrong wrong marked", wrong >= 19)
        assertTrue("the right ones are read", by.getValue("good-stop").all { it.session.word in it.take.shown && it.take.review.isEmpty() })
    }

    /** Verses of Yasin and al-Mulk: the last word right, left out or another, and the reader goes on or stops there; 24 of each. */
    private fun lastWords() = replay("last-words").groupBy { it.session.kind }.onEach { assertEquals(it.key, 24, it.value.size) }

    private val Session.word get() = ids.of(at)

    private operator fun ReviewItem.contains(word: Int) = word in firstWordId..lastWordId

    @Test
    fun `closing words leave no mark on a verse not begun`() {
        val closings = replay("closing")
        val told = closings.count { o -> o.told.any { it.first >= o.session.faultMs } }
        val kept = closings.count { o ->
            val finished = o.session.at.let { ids.of(WordAt(it.surah, it.ayah - 1, Int.MAX_VALUE / 2)) }
            o.kept.any { it.item.firstWordId > finished }
        }
        println("Closing words, ${closings.size} times: told $told, kept $kept")
        assertTrue("told of a mistake in $told of ${closings.size}", told <= 1)
        assertEquals(0, kept)
    }

    /** A word early or late is the same place, and a passage left out is as long as it was. */
    private fun ReviewItem.isAt(session: Session): Boolean {
        val word = ids.of(session.at)
        return lastWordId >= word - 1 && firstWordId <= word + FAULTS.getValue(session.kind)
    }

    private fun replay(file: String): List<Outcome> = sessions(file).map { session ->
        val meter = VoiceMeter()
        val log = ReciteLog(ids)
        var take = ReciteTake(ids)
        var now = 0L
        val tinted = ArrayList<Pair<Long, ReviewItem>>()
        val told = ArrayList<Pair<Long, ReviewItem>>()
        for (step in session.steps) {
            val before = take
            if (step.loud != null) now += 100
            for (heard in step.heard + listOfNotNull(step.loud?.let { meter.hear(it, ReciteSound.RATE / 10) })) {
                val next = take.hear(heard)
                if (next !== take) log.follow(next)
                take = next
            }
            take.review.lastOrNull { item -> before.review.none { it.touches(item) } }?.let { tinted += now to it }
            take.newsSince(before)?.let { told += now to it }
        }
        Outcome(session, tinted, told, log.places(), take.ended())
    }

    private fun sessions(file: String): List<Session> {
        val out = ArrayList<Session>()
        var head = emptyList<String>()
        var steps = ArrayList<Step>()
        var heard = ArrayList<Heard>()
        fun word(text: String) = text.split(':').map(String::toInt).let { (surah, ayah, word) -> WordAt(surah, ayah, word) }
        fun close() {
            if (head.isEmpty()) return
            // Where there is no fault, the word it began with.
            out += Session(head[1], word(head[3].takeIf { it != "-" } ?: head[5]), head[4].toLong(), steps)
            steps = ArrayList()
        }
        lines(file).forEach { line ->
            val f = line.split(' ')
            when (f[0]) {
                "#" -> { close(); head = f.drop(1) }
                "P" -> heard += Heard.Place(
                    word(f[1]), word(f[2]), f.getOrNull(4)?.split(',')?.map(::word).orEmpty(), off = f[3].toDouble()
                )
                "D" -> Heard.Doubt.of(f[1], word(f[3]), f[2], f[4], f[5] == "true", due = f[6], heard = f[7])?.let { heard += it }
                "T" -> for (loud in f.drop(1)) { steps += Step(heard, loud.toFloat()); heard = ArrayList() }
                "E" -> { steps += Step(heard, null); heard = ArrayList() }
            }
        }
        close()
        return out
    }

    private companion object {
        /** The planted faults, and over how many words each may be marked. */
        val FAULTS = mapOf("wrong" to 1, "similar" to 1, "omit" to 1, "omit3" to 3, "skip" to 12, "added" to 1)

        fun lines(file: String): List<String> = ReciteReplayTest::class.java.getResourceAsStream("/recite/$file.txt.gz")!!
            .let(::GZIPInputStream).bufferedReader().useLines { it.filter(String::isNotEmpty).toList() }

        /** How many words each verse has, by surah. */
        val words: List<List<Int>> by lazy { lines("words").map { it.split(' ').map(String::toInt) } }

        /** The ids run on through the whole Quran, and each verse's number has one after its last word. */
        val ids: WordIds by lazy {
            val surahOf = listOf(0) + words.flatMapIndexed { i, verses -> List(verses.size) { i + 1 } }
            val firstWord = listOf(0) + words.flatten().runningFold(1) { first, count -> first + count + 1 }
            WordIds(surahOf.toIntArray(), firstWord.toIntArray())
        }
    }
}
