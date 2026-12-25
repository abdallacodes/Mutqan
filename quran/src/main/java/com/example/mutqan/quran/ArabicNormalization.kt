package com.example.mutqan.quran

/**
 * Robust Arabic normalization utility for Quranic search.
 * Handles Uthmani script discrepancies vs standard user input.
 */
object ArabicNormalization {

    private const val ALIF = '\u0627'
    private const val DAGGER_ALIF = '\u0670'
    private const val WAW = '\u0648'
    private const val HEH = '\u0647'
    private const val TEH_MARBUTA = '\u0629'
    private const val YEH = '\u064A'
    private const val ALIF_MAKSURA = '\u0649'

    /**
     * [text] as the search compares it: without the harakat and the Quran's marks, every alif and hamza (and a run of
     * them) one alif, ى as ي and ة as ه. A waw written for an alif before ة or ه (الصلوة, الصلوٰة) is that alif.
     *
     * It goes over the letters once and uses no patterns, because the search index runs it over every word of the Quran:
     * with patterns, the first search after the app starts was a long wait.
     */
    fun normalizeForSearch(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            when (val ch = text[i]) {
                WAW -> {
                    // The dagger alif over the waw may be written or not.
                    val next = if (text.getOrNull(i + 1) == DAGGER_ALIF) i + 2 else i + 1
                    val after = text.getOrNull(next)
                    if (after == TEH_MARBUTA || after == HEH) {
                        out.appendAlif()
                        i = next
                        continue
                    }
                    out.append(ch)
                }
                // ء آ أ ؤ إ ئ ا, then the dagger alif and ٱ
                in '\u0621'..'\u0627', DAGGER_ALIF, '\u0671' -> out.appendAlif()
                // The harakat and all the Quranic symbols
                in '\u064B'..'\u065F', in '\u06D6'..'\u06ED' -> Unit
                ALIF_MAKSURA -> out.append(YEH)
                TEH_MARBUTA -> out.append(HEH)
                else -> out.append(ch)
            }
            i++
        }
        return out.trim().toString()
    }

    /** Adds an alif, unless one is there already: a run of them counts as one. */
    private fun StringBuilder.appendAlif() {
        if (isEmpty() || this[length - 1] != ALIF) append(ALIF)
    }
}
