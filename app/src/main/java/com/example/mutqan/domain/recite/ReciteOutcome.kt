package com.example.mutqan.domain.recite

import com.example.mutqan.domain.MistakeTag
import com.example.mutqan.domain.RecallOutcome

/**
 * A recitation taken as a revision of its pages. It is only ever suggested: the reader confirms the result, or gives another.
 */
object ReciteOutcome {
    /** [slips]: the places that were marked; [helped]: the reader was given a word, or looked at a verse. */
    fun suggested(slips: Int, helped: Boolean, pages: Int): RecallOutcome = when {
        helped || slips > MOST_A_PAGE * pages.coerceAtLeast(1) -> RecallOutcome.HINTED
        slips > 0 -> RecallOutcome.SELF_CORRECTED
        else -> RecallOutcome.INDEPENDENT
    }

    fun tags(kinds: Collection<ReviewKind>): Set<MistakeTag> = kinds.mapTo(LinkedHashSet()) {
        when (it) {
            ReviewKind.MISSED -> MistakeTag.OMISSION
            ReviewKind.OTHER -> MistakeTag.SUBSTITUTION
            ReviewKind.EXTRA -> MistakeTag.ADDITION
            ReviewKind.PROMPTED -> MistakeTag.PROMPT_NEEDED
            ReviewKind.PAUSED -> MistakeTag.HESITATION
        }
    }

    /** Whether a page of these [words] was recited: at least half of them were [said]. */
    fun isRecited(words: List<Int>, said: (Int) -> Boolean): Boolean = words.isNotEmpty() && words.count(said) * 2 >= words.size

    /** [pages] as runs of pages that follow one another. */
    fun runs(pages: Collection<Int>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (page in pages.toSortedSet()) {
            val before = out.lastOrNull()
            if (before != null && page == before.last + 1) out[out.lastIndex] = before.first..page else out += page..page
        }
        return out
    }

    /** More slips than this on a page, and it was not recited without help. */
    private const val MOST_A_PAGE = 2
}
