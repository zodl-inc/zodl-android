package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouterImpl
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import co.electriccoin.zcash.ui.screen.toomanynotes.TooManyNotesArgs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * A deposit that fails to build under the open quote screen, after a provider switch, reaches the real router's
 * rendezvous pipeline as one command. Closing the quote screen and showing the failure as two commands sent back to
 * back drops the second one while the navigator is still busy with the first, leaving the user on the swap form with
 * no failure shown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteFailureNavigationTest {
    private lateinit var dispatcher: TestDispatcher
    private lateinit var router: NavigationRouterImpl
    private lateinit var navigateToTooManyNotes: NavigateToTooManyNotesUseCase
    private val zashiProposalRepository = mockk<ZashiProposalRepository>(relaxed = true)
    private val quote =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal("100"),
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal.ONE,
            depositAddress = "deposit",
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = SwapProvider.NEAR
        )

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        router = NavigationRouterImpl()
        navigateToTooManyNotes = NavigateToTooManyNotesUseCase(router)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun insufficientFundsReplacesTheQuoteScreenInOneCommand() =
        runTest(dispatcher) {
            val commands = collectedCommands()
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                InsufficientFundsException()

            useCase().build(quote, mockk(relaxed = true), isQuoteScreenOpen = true)
            runCurrent()

            assertEquals(
                listOf(NavigationCommand.ReplaceFrom(SwapQuoteArgs::class, listOf(InsufficientFundsArgs))),
                commands
            )
        }

    @Test
    fun aGeneralErrorReplacesTheQuoteScreenInOneCommand() =
        runTest(dispatcher) {
            val commands = collectedCommands()
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                IllegalStateException("build failed")

            useCase().build(quote, mockk(relaxed = true), isQuoteScreenOpen = true)
            runCurrent()

            assertEquals(listOf(NavigationCommand.ReplaceFrom(SwapQuoteArgs::class, listOf(ErrorDialog))), commands)
        }

    /**
     * The swap form, collecting the hand-over as SwapVM does, replaces the quote screen by the sheet in one command.
     */
    @Test
    fun tooManyNotesHandedToTheSwapFormReplacesTheQuoteScreenInOneCommand() =
        runTest(dispatcher) {
            val commands = collectedCommands()
            backgroundScope.launch {
                navigateToTooManyNotes.swapFormRequests.collectLatest { navigateToTooManyNotes.replacingQuote(it) }
            }
            runCurrent()
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                TransactionProposalNotCreatedException(
                    TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
                )

            useCase().build(quote, mockk(relaxed = true), isQuoteScreenOpen = true)
            runCurrent()

            val command = assertIs<NavigationCommand.ReplaceFrom>(commands.single())
            assertEquals(SwapQuoteArgs::class, command.route)
            assertIs<TooManyNotesArgs>(command.routes.single())
        }

    private fun TestScope.collectedCommands(): List<BaseNavigationCommand> {
        val commands = mutableListOf<BaseNavigationCommand>()
        backgroundScope.launch { router.observePipeline().collect { commands += it } }
        runCurrent()
        return commands
    }

    private fun useCase(): CreateSwapProposalUseCase {
        val account = mockk<ZodlAccount> { every { isSpendable } returns true }
        val synchronizer = mockk<Synchronizer> { coEvery { validateAddress(any()) } returns AddressType.Unified }
        return CreateSwapProposalUseCase(
            navigationRouter = router,
            navigateToErrorUseCase = NavigateToErrorUseCase(router),
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = mockk(relaxed = true),
            ledgerProposalPipeline = mockk(relaxed = true),
            accountDataSource = mockk<AccountDataSource> { coEvery { getSelectedAccount() } returns account },
            synchronizerProvider = mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns synchronizer },
            navigateToTooManyNotes = navigateToTooManyNotes
        )
    }
}
