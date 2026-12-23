package co.electriccoin.zcash.ui.screen.restore.length

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.screen.restore.seed.RestoreSeedArgs
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class RestoreLengthVMTest {
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun twentyFourWordsArePickedAtTheStart() {
        val vm = RestoreLengthVM(navigationRouter)

        assertEquals(listOf(false, false, true), vm.checked())

        vm.state.value.nextButton
            .onClick()

        verify(exactly = 1) { navigationRouter.forward(RestoreSeedArgs(wordCount = 24)) }
    }

    @Test
    fun nextOpensTheGridForThePickedLength() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = RestoreLengthVM(navigationRouter)
            backgroundScope.launch { vm.state.collect {} }

            listOf(12, 18, 24).forEachIndexed { index, wordCount ->
                vm.state.value.options[index]
                    .onClick()

                assertEquals(List(3) { it == index }, vm.checked())

                vm.state.value.nextButton
                    .onClick()

                verify(exactly = 1) { navigationRouter.forward(RestoreSeedArgs(wordCount = wordCount)) }
            }
        }

    @Test
    fun comingBackFromTheGridShowsTwentyFourWordsAgain() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = RestoreLengthVM(navigationRouter)
            backgroundScope.launch { vm.state.collect {} }
            vm.state.value.options[0]
                .onClick()

            // A rotation hides the screen too, without leaving it
            vm.onHidden()
            assertEquals(listOf(true, false, false), vm.checked())

            vm.state.value.nextButton
                .onClick()
            assertEquals(listOf(true, false, false), vm.checked())

            vm.onHidden()
            assertEquals(listOf(false, false, true), vm.checked())
        }

    private fun RestoreLengthVM.checked() = state.value.options.map { it.isChecked }
}
