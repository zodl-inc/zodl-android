package co.electriccoin.zcash.ui.common.usecase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ValidateSeedUseCaseTest {
    private val validateSeed = ValidateSeedUseCase()

    @Test
    fun acceptsTwelveWords() = assertAccepted(List(11) { "abandon" } + "about")

    @Test
    fun acceptsEighteenWords() = assertAccepted(List(17) { "abandon" } + "agent")

    @Test
    fun acceptsTwentyFourWords() = assertAccepted(List(23) { "abandon" } + "art")

    @Test
    fun rejectsAValidShorterPhraseWithEmptyFieldsAfterIt() {
        assertNull(validateSeed(List(11) { "abandon" } + "about" + List(12) { "" }))
        assertNull(validateSeed(List(17) { "abandon" } + "agent" + List(6) { " " }))
    }

    @Test
    fun rejectsUnsupportedWordCount() {
        assertNull(validateSeed(List(14) { "abandon" } + "address"))
    }

    @Test
    fun rejectsMissingWordInTheMiddle() {
        val words = List(11) { "abandon" } + "about"

        assertNull(validateSeed(words.take(6) + "" + words.drop(7)))
    }

    @Test
    fun rejectsInvalidChecksum() {
        assertNull(validateSeed(List(12) { "abandon" }))
    }

    private fun assertAccepted(words: List<String>) {
        assertEquals(words, assertNotNull(validateSeed(words)).split)
    }
}
