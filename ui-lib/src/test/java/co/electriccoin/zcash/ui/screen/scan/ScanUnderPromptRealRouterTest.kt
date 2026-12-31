package co.electriccoin.zcash.ui.screen.scan

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.CustomNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.NavigationRouterImpl
import co.electriccoin.zcash.ui.common.gift.GiftNavigator
import co.electriccoin.zcash.ui.common.model.CrossPayParseResult
import co.electriccoin.zcash.ui.common.model.CrossPayRequestParser
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkPrefixes
import co.electriccoin.zcash.ui.common.usecase.NavigateToScanGenericAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.OnAddressScannedUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.entryOf
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactArgs
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.home.HomeArgs
import co.electriccoin.zcash.ui.screen.more.MoreArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.coroutines.CoroutineContext
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The scans of [ScanUnderPromptTest] through the real [NavigationRouterImpl]: it loses a command sent while its
 * collector is still busy, so a result held back by a prompt must be sent once the collector listens again. As on a
 * device, the collector and the back stack reports are dispatched, while Main runs inline.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanUnderPromptRealRouterTest {
    private lateinit var dispatcher: TestDispatcher

    private lateinit var router: NavigationRouter

    private val backStack = MutableStateFlow(listOf<Any>(HomeArgs))

    private val giftLinks = mutableListOf<String>()

    private val parseZip321 =
        mockk<Zip321ParseUriValidationUseCase> {
            coEvery { this@mockk.invoke(any()) } returns Zip321ParseUriValidation.Invalid
        }

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(InlineMainDispatcher(dispatcher))
        router = NavigationRouterImpl()
        mockkObject(CrossPayRequestParser)
        coEvery { CrossPayRequestParser.parse(any()) } returns CrossPayParseResult.NotAPaymentRequest
    }

    @AfterTest
    fun tearDown() {
        unmockkObject(CrossPayRequestParser)
        Dispatchers.resetMain()
    }

    @Test
    fun theAddressScannerOpensAHeldBackGiftLinkOnce() =
        runTest(dispatcher) {
            val vm = addressScannerUnderPrompt()

            vm.onScanned(GIFT_LINK)
            runCurrent()
            assertEquals(emptyList(), giftLinks)
            closePrompt()

            assertEquals(listOf(GIFT_LINK), giftLinks)
            assertEquals(listOf(HomeArgs, GIFT_SCREEN), backStack.value)
        }

    @Test
    fun theAddressScannerOpensAHeldBackAddressOnce() =
        runTest(dispatcher) {
            val vm = addressScannerUnderPrompt()

            vm.onScanned(ADDRESS)
            runCurrent()
            closePrompt()

            assertEquals(listOf(HomeArgs, AddZashiABContactArgs(ADDRESS)), backStack.value)
        }

    @Test
    fun aSecondPromptUnderTheFirstHoldsTheResultsBackAsWell() =
        runTest(dispatcher) {
            listOf(GIFT_LINK to GIFT_SCREEN, ADDRESS to AddZashiABContactArgs(ADDRESS)).forEach { (code, screen) ->
                backStack.value = listOf(HomeArgs)
                val vm = addressScannerUnderPrompt()
                backStack.update { it + ErrorDialog }

                vm.onScanned(code)
                runCurrent()
                closePrompt()
                assertEquals(ErrorDialog, backStack.value.last())
                closePrompt()

                assertEquals(listOf(HomeArgs, screen), backStack.value)
            }
            assertEquals(listOf(GIFT_LINK), giftLinks)
        }

    /** The prompt is closed by the back command of its own button rather than by the back gesture. */
    @Test
    fun aPromptClosedThroughTheRouterReleasesTheGiftLink() =
        runTest(dispatcher) {
            val vm = addressScannerUnderPrompt()

            vm.onScanned(GIFT_LINK)
            runCurrent()
            router.back()
            runCurrent()

            assertEquals(listOf(GIFT_LINK), giftLinks)
            assertEquals(listOf(HomeArgs, GIFT_SCREEN), backStack.value)
        }

    @Test
    fun theGenericScannerOpensAHeldBackGiftLinkOnce() =
        runTest(dispatcher) {
            val vm = genericScannerUnderPrompt {}

            vm.onScanned(GIFT_LINK)
            runCurrent()
            router.back()
            runCurrent()

            assertEquals(listOf(GIFT_LINK), giftLinks)
            assertEquals(listOf(HomeArgs, GIFT_SCREEN), backStack.value)
        }

    @Test
    fun theGenericScannerClosesOnce() =
        runTest(dispatcher) {
            val vm = genericScannerUnderPrompt { closeScanner() }

            vm.onScanned(ADDRESS)
            runCurrent()
            router.back()
            runCurrent()

            assertEquals(listOf<Any>(HomeArgs), backStack.value)
        }

    @Test
    fun theGenericScannerIsReplacedAfterASecondPrompt() =
        runTest(dispatcher) {
            val vm = genericScannerUnderPrompt { replaceScanner(SwapArgs) }
            backStack.update { it + ErrorDialog }

            vm.onScanned(ADDRESS)
            runCurrent()
            closePrompt()
            assertEquals(ErrorDialog, backStack.value.last())
            closePrompt()

            assertEquals(listOf(HomeArgs, SwapArgs), backStack.value)
        }

    @Test
    fun theGenericScannerOpensAGiftLinkAfterASecondPrompt() =
        runTest(dispatcher) {
            val vm = genericScannerUnderPrompt {}
            backStack.update { it + ErrorDialog }

            vm.onScanned(GIFT_LINK)
            runCurrent()
            closePrompt()
            assertEquals(emptyList(), giftLinks)
            closePrompt()

            assertEquals(listOf(GIFT_LINK), giftLinks)
            assertEquals(listOf(HomeArgs, GIFT_SCREEN), backStack.value)
        }

    private fun TestScope.addressScannerUnderPrompt(): ScanZashiAddressVM {
        if (giftLinks.isEmpty()) startNavigationHost()
        val wallet = mockk<Synchronizer> { coEvery { validateAddress(any()) } returns AddressType.Unified }
        val synchronizerProvider = mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns wallet }
        val args = ScanArgs(ScanFlow.ADDRESS_BOOK)
        backStack.update { it + args + ErrorDialog }
        runCurrent()
        return ScanZashiAddressVM(
            args = args,
            synchronizerProvider = synchronizerProvider,
            zip321ParseUriValidationUseCase = parseZip321,
            onAddressScanned = OnAddressScannedUseCase(router, mockk(), mockk(), synchronizerProvider),
            zip321Scanned = mockk(),
            giftNavigator = RouterGiftNavigator(),
            navigationRouter = router,
        )
    }

    private fun TestScope.genericScannerUnderPrompt(
        onResult: NavigateToScanGenericAddressUseCase.() -> Unit
    ): ScanGenericAddressVM {
        startNavigationHost()
        val navigateToScanAddress = NavigateToScanGenericAddressUseCase(router)
        backgroundScope.launch(Dispatchers.Main) {
            if (navigateToScanAddress() != null) navigateToScanAddress.onResult()
        }
        runCurrent()
        val vm =
            ScanGenericAddressVM(
                args = assertIs<ScanGenericAddressArgs>(backStack.value.last()),
                parseZip321 = parseZip321,
                navigateToScanAddress = navigateToScanAddress,
                giftNavigator = RouterGiftNavigator(),
                navigationRouter = router,
            )
        backStack.update { it + ErrorDialog }
        runCurrent()
        return vm
    }

    /** Executes the router's commands and reports the back stack, as RootNavGraph does. */
    private fun TestScope.startNavigationHost() {
        backgroundScope.launch { router.observePipeline().collect(::execute) }
        backgroundScope.launch {
            backStack.collect { stack -> router.onBackStackChanged(stack.map { it::class.simpleName }) }
        }
        runCurrent()
    }

    private fun execute(command: BaseNavigationCommand) {
        when (command) {
            is CustomNavigationCommand -> command.block(entryOf(backStack.value.last()::class))?.let(::execute)
            is NavigationCommand.Back -> backStack.update { it.dropLast(1) }
            is NavigationCommand.Forward -> backStack.update { it + command.routes }
            is NavigationCommand.Replace -> backStack.update { it.dropLast(1) + command.routes }
            else -> error("Unexpected $command")
        }
    }

    /** The back gesture pops the prompt without the router. */
    private fun TestScope.closePrompt() {
        backStack.update { it.dropLast(1) }
        runCurrent()
    }

    /** Navigates as the gift card module's own implementation, which ui-lib cannot reach. */
    private inner class RouterGiftNavigator : GiftNavigator {
        override fun openScanner() = Unit

        override fun isGiftCardLink(text: String): Boolean = GiftCardLinkPrefixes.matches(text)

        override fun replaceWithRedeem(scanner: KClass<*>, link: String, onDropped: () -> Unit) =
            router.ifOnTop(scanner, onDropped) {
                giftLinks += link
                NavigationCommand.Replace(listOf(GIFT_SCREEN))
            }
    }
}

/** Runs a resumed coroutine inline, as Main.immediate does on the main thread, and dispatches only what yields. */
@OptIn(InternalCoroutinesApi::class)
private class InlineMainDispatcher(
    private val dispatcher: TestDispatcher
) : CoroutineDispatcher(),
    Delay by dispatcher {
    override fun isDispatchNeeded(context: CoroutineContext) = false

    override fun dispatch(context: CoroutineContext, block: Runnable) = dispatcher.dispatch(context, block)
}

private val GIFT_SCREEN = MoreArgs
private const val ADDRESS = "zs1address"
private const val GIFT_LINK = "https://gift.zodl.com/#v=1&key=zgift1test&height=3100000"
