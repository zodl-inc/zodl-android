package co.electriccoin.zcash.ui.screen.restore.length

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.screen.restore.info.SeedInfo
import co.electriccoin.zcash.ui.screen.restore.seed.RestoreSeedArgs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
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
    private val routesLeftBackStack = MutableSharedFlow<Set<String>>()

    private val navigationRouter =
        mockk<NavigationRouter>(relaxed = true) {
            every { observeRoutesLeftBackStack() } returns routesLeftBackStack
        }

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

    /** Only leaving the grid resets the choice, closing the help sheet keeps it. */
    @Test
    fun comingBackFromTheGridShowsTwentyFourWordsAgain() =
        runTest(UnconfinedTestDispatcher()) {
            val vm = RestoreLengthVM(navigationRouter)
            backgroundScope.launch { vm.state.collect {} }
            vm.state.value.options[0]
                .onClick()

            vm.state.value.nextButton
                .onClick()

            routesLeftBackStack.emit(setOfNotNull(SeedInfo::class.qualifiedName))
            assertEquals(listOf(true, false, false), vm.checked())

            routesLeftBackStack.emit(setOf("${RestoreSeedArgs::class.qualifiedName}/{wordCount}"))
            assertEquals(listOf(false, false, true), vm.checked())
        }

    private fun RestoreLengthVM.checked() = state.value.options.map { it.isChecked }
}
