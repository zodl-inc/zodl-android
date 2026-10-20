package co.electriccoin.zcash.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [NavigationRouterImpl.observeRoutesLeftBackStack] reports a route only once it is gone from the reported back
 * stack, so a screen opened forward from a form does not end the form's work, while any pop that removes it does.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NavigationRouterBackStackTest {
    private lateinit var dispatcher: TestDispatcher

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun popOfAFormReportsIt() =
        runTest(dispatcher) {
            assertEquals(listOf(setOf(SWAP)), routesLeft(listOf(HOME, SWAP), listOf(HOME)))
        }

    @Test
    fun forwardNavigationFromAFormReportsNothing() =
        runTest(dispatcher) {
            assertEquals(emptyList(), routesLeft(listOf(HOME, SWAP), listOf(HOME, SWAP, QUOTE)))
        }

    @Test
    fun popOfAScreenAboveAFormReportsOnlyThatScreen() =
        runTest(dispatcher) {
            assertEquals(listOf(setOf(QUOTE)), routesLeft(listOf(HOME, PAY, QUOTE), listOf(HOME, PAY)))
        }

    @Test
    fun backToRootReportsEveryPoppedScreen() =
        runTest(dispatcher) {
            assertEquals(listOf(setOf(PAY, QUOTE)), routesLeft(listOf(HOME, PAY, QUOTE), listOf(HOME)))
        }

    @Test
    fun replacingAFormReportsIt() =
        runTest(dispatcher) {
            assertEquals(listOf(setOf(SWAP)), routesLeft(listOf(HOME, SWAP), listOf(HOME, QUOTE)))
        }

    @Test
    fun theFirstBackStackReportsNothing() =
        runTest(dispatcher) {
            assertEquals(emptyList(), routesLeft(listOf(HOME, SWAP)))
        }

    @Test
    fun everyChangeIsReportedSeparately() =
        runTest(dispatcher) {
            assertEquals(
                listOf(setOf(QUOTE), setOf(SWAP)),
                routesLeft(listOf(HOME, SWAP, QUOTE), listOf(HOME, SWAP), listOf(HOME))
            )
        }

    private fun TestScope.routesLeft(vararg backStacks: List<String?>): List<Set<String>> {
        val router = NavigationRouterImpl()
        val emitted = mutableListOf<Set<String>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            router.observeRoutesLeftBackStack().toList(emitted)
        }
        backStacks.forEach { router.onBackStackChanged(it) }
        runCurrent()
        return emitted
    }

    private companion object {
        const val HOME = "home"
        const val SWAP = "swap"
        const val PAY = "pay"
        const val QUOTE = "quote"
    }
}
