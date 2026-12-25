package dev.marc.japanesehelper.core

import dev.marc.japanesehelper.core.text.WordFrequency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WordFrequencyTest {
    @Test
    fun wholeWordBeatsItsFirstKanji() {
        // 普通 et 不通 ; 不 (101) est plus fréquent que 普 (757)
        assertTrue(WordFrequency.of(FUTSUU, 757)!! < WordFrequency.of(CUT_OFF, 101)!!)
    }

    @Test
    fun farRarerHomophonesAreNegligible() {
        val normal = WordFrequency.of(FUTSUU, null)
        assertTrue(WordFrequency.negligible(WordFrequency.of(CUT_OFF, null), normal))
        assertTrue(!WordFrequency.negligible(normal, normal))
        // Fréquence inconnue : dans le doute, on garde
        assertTrue(!WordFrequency.negligible(WordFrequency.of(-1, 1), normal))
    }

    @Test
    fun unknownWordsComeAfterKnownOnes() {
        assertEquals(1001, WordFrequency.of(-1, 1))
        assertEquals(null, WordFrequency.of(-1, null))
    }

    private companion object {
        const val FUTSUU = 1497190L
        const val CUT_OFF = 1493860L
    }
}
