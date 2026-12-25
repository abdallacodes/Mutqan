package com.example.mutqan.quran

import org.junit.Assert.assertEquals
import org.junit.Test

class ArabicNormalizationTest {

    @Test
    fun testHamzaAlifSymmetry() {
        val standard = ArabicNormalization.normalizeForSearch("اتيناهم")
        val uthmani = ArabicNormalization.normalizeForSearch("ءاتيناهم")
        
        assertEquals("Standard and Uthmani Hamza-Alif should match", standard, uthmani)
        
        val madda = ArabicNormalization.normalizeForSearch("آتيناهم")
        assertEquals("Madda Alif should also match", standard, madda)
    }

    @Test
    fun testOmittedAlifSymmetry() {
        val standard = ArabicNormalization.normalizeForSearch("الصلوات")
        // Note: The second string contains the Dagger Alif (U+0670) on the Waw
        val uthmani = ArabicNormalization.normalizeForSearch("الصلو\u0670ت")
        
        assertEquals("Standard Alif and Uthmani Dagger Alif should match", standard, uthmani)
    }

    @Test
    fun testWawAlifSymmetry() {
        val standard = ArabicNormalization.normalizeForSearch("الصلاة")
        val uthmani = ArabicNormalization.normalizeForSearch("الصلو\u0670ة") // الصلوٰة
        
        assertEquals("Modern Alif and Uthmani Waw-Dagger-Teh pattern should match", standard, uthmani)
        
        val uthmaniSimple = ArabicNormalization.normalizeForSearch("الصلوة")
        assertEquals("Modern Alif and Uthmani Waw-Teh pattern should match", standard, uthmaniSimple)
    }

    @Test
    fun testCharacterUnification() {
        assertEquals("ى should match ي", 
            ArabicNormalization.normalizeForSearch("موسى"), 
            ArabicNormalization.normalizeForSearch("موسي")
        )
        assertEquals("ة should match ه", 
            ArabicNormalization.normalizeForSearch("الجنة"), 
            ArabicNormalization.normalizeForSearch("الجنه")
        )
    }

    /** How the text was normalized before it was done in one pass, a pattern for each step: what it must still give. */
    private fun byPatterns(text: String): String {
        if (text.isBlank()) return ""
        return text
            .replace(Regex("\u0648\u0670?([\u0629\u0647])"), "\u0627$1")
            .replace("\u0670", "\u0627")
            .replace(Regex("[\u064B-\u065F\u06D6-\u06ED]"), "")
            .replace(Regex("[\u0621\u0622\u0623\u0624\u0625\u0626\u0671]"), "\u0627")
            .replace(Regex("\u0627+"), "\u0627")
            .replace("\u0649", "\u064A")
            .replace("\u0629", "\u0647")
            .trim()
    }

    @Test
    fun `one pass over the letters gives what the patterns gave`() {
        // Every letter and mark a step looks for, the ends of the two ranges of marks and what lies just past them,
        // a few plain letters, a digit and spaces.
        val letters = ("\u0621\u0622\u0623\u0624\u0625\u0626\u0627\u0671\u0670\u0648\u0647\u0629\u0649\u064A" +
            "\u064A\u064B\u064E\u0651\u0653\u0654\u065F\u0660\u06D5\u06D6\u06DF\u06ED\u06EE" +
            "\u0628\u0644\u0645\u0646\u0640 5\u00A0\n").toCharArray()
        val random = java.util.Random(604)
        repeat(100_000) {
            val text = String(CharArray(random.nextInt(9)) { letters[random.nextInt(letters.size)] })
            assertEquals(byPatterns(text), ArabicNormalization.normalizeForSearch(text))
        }
    }
}
