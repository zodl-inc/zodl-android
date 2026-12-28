package co.electriccoin.zcash.ui.screen.restore.seed

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.usecase.ValidateSeedUseCase
import co.electriccoin.zcash.ui.design.component.SeedWordInnerTextFieldState
import co.electriccoin.zcash.ui.screen.restore.height.RestoreHeight
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RestoreSeedVMTest {
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun theGridHasOneEmptyFieldPerWord() {
        listOf(12, 18, 24).forEach { wordCount ->
            val state = vm(wordCount).stateWith(List(wordCount) { "" })

            assertFalse(state.nextButton.isEnabled)
        }
    }

    @Test
    fun aFullValidPhraseOfEachLengthGoesToTheHeight() {
        listOf(TWELVE, EIGHTEEN, TWENTY_FOUR).forEach { words ->
            val vm = vm(words.size)
            vm.type(words)

            val state = vm.stateWith(words)
            assertTrue(state.nextButton.isEnabled)
            state.nextButton.onClick()

            verify(exactly = 1) { navigationRouter.forward(RestoreHeight(words.joinToString(" "))) }
        }
    }

    /** The first 12 or 18 words of a 24-word phrase can have a valid checksum of their own. */
    @Test
    fun aValidShorterPhraseDoesNotEnableNextInALongerGrid() {
        listOf(TWELVE, EIGHTEEN).forEach { words ->
            val vm = vm(24)
            vm.type(words)

            assertFalse(vm.stateWith(words + List(24 - words.size) { "" }).nextButton.isEnabled)
        }
    }

    @Test
    fun aWrongChecksumKeepsNextDisabled() {
        val words = List(12) { "abandon" }
        val vm = vm(12)
        vm.type(words)

        assertFalse(vm.stateWith(words).nextButton.isEnabled)
    }

    /** A longer phrase squeezed into the 12-word grid by typing several words into its first field. */
    @Test
    fun aValidLongerPhraseDoesNotEnableNextInAShorterGrid() {
        listOf(EIGHTEEN, TWENTY_FOUR).forEach { words ->
            val wordsInFirstField = words.size - 11
            val fields = listOf(words.take(wordsInFirstField).joinToString(" ")) + words.drop(wordsInFirstField)
            val vm = vm(12)
            vm.type(fields)

            assertFalse(vm.stateWith(fields).nextButton.isEnabled)
        }
    }

    @Test
    fun capitalLettersEnableNextAndGoToTheHeightInLowercase() {
        val words = List(11) { "Abandon" } + "ABOUT"
        val vm = vm(12)
        vm.type(words)

        val state = vm.stateWith(words)
        assertTrue(state.nextButton.isEnabled)
        state.nextButton.onClick()

        verify(exactly = 1) { navigationRouter.forward(RestoreHeight(TWELVE.joinToString(" "))) }
    }

    private fun vm(wordCount: Int) =
        RestoreSeedVM(
            args = RestoreSeedArgs(wordCount),
            navigationRouter = navigationRouter,
            validateSeed = ValidateSeedUseCase()
        )

    private fun RestoreSeedVM.type(words: List<String>) {
        val fields = state { true }.seed.values
        words.forEachIndexed { index, word -> fields[index].onValueChange(SeedWordInnerTextFieldState(word)) }
    }

    private fun RestoreSeedVM.stateWith(words: List<String>) =
        state { state -> state.seed.values.map { it.innerState.value } == words }
            .also { assertEquals(words.size, it.seed.values.size) }

    /** Waits out the combine of words and validation: the last word and its validation arrive separately. */
    private fun RestoreSeedVM.state(predicate: (RestoreSeedState) -> Boolean) =
        runBlocking {
            withTimeout(TIMEOUT_MILLIS) {
                state.first { it != null && predicate(it) }
                delay(SETTLE_MILLIS)
                checkNotNull(state.first { it != null && predicate(it) })
            }
        }
}

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 200L
private val TWELVE = List(11) { "abandon" } + "about"
private val EIGHTEEN = List(17) { "abandon" } + "agent"
private val TWENTY_FOUR = List(23) { "abandon" } + "art"
