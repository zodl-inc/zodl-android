package co.electriccoin.zcash.ui.common.usecase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ValidateSeedUseCaseTest {
    private val validateSeed = ValidateSeedUseCase()

    @Test
    fun acceptsTwelveWordsWithEmptyFieldsAfterThem() {
        val words = List(11) { "abandon" } + "about"

        val seed = validateSeed(words + List(12) { "" })

        assertEquals(words, assertNotNull(seed).split)
    }

    @Test
    fun acceptsEighteenWordsWithEmptyFieldsAfterThem() {
        val words = List(17) { "abandon" } + "agent"

        val seed = validateSeed(words + List(6) { " " })

        assertEquals(words, assertNotNull(seed).split)
    }

    @Test
    fun acceptsTwentyFourWords() {
        val words = List(23) { "abandon" } + "art"

        assertEquals(words, assertNotNull(validateSeed(words)).split)
    }

    @Test
    fun rejectsUnsupportedWordCount() {
        val words = List(14) { "abandon" } + "about"

        assertNull(validateSeed(words + List(9) { "" }))
    }

    @Test
    fun rejectsMissingWordInTheMiddle() {
        val words = List(11) { "abandon" } + "about"

        assertNull(validateSeed(words.take(6) + "" + words.drop(7) + List(12) { "" }))
    }

    @Test
    fun rejectsInvalidChecksum() {
        val words = List(11) { "abandon" } + "abandon"

        assertNull(validateSeed(words + List(12) { "" }))
    }
}
