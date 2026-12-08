package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.CustomNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouterImpl
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.pay.PayArgs
import co.electriccoin.zcash.ui.screen.swap.SwapArgs
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * A swap deposit stopped by [ExpiredSwapQuoteGuardUseCase] reaches the real router's rendezvous pipeline as one
 * command, which closes every screen above the swap or pay form, keeping the form, and shows the error on top of it.
 * Going back to the form and showing the error as two commands sent back to back drops the second one while the
 * navigator is still busy with the first, leaving the user on the form with no error shown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExpiredSwapQuoteNavigationTest {
    private lateinit var dispatcher: TestDispatcher
    private lateinit var router: NavigationRouterImpl
    private val selectedQuote = MutableStateFlow<SwapQuoteData?>(null)
    private val swapRepository = mockk<SwapRepository>(relaxed = true) { every { quote } returns selectedQuote }

    @BeforeTest
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        router = NavigationRouterImpl()
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun anExpiredSwapShowsTheErrorOnTheSwapFormInOneCommand() =
        runTest(dispatcher) {
            val commands = collectedCommands()
            val quote = quote(deadline = Clock.System.now() - 1.minutes, mode = SwapMode.EXACT_INPUT)
            selectedQuote.value = SwapQuoteData.Success(quote)

            assertTrue(guard()(proposal(quote)))
            runCurrent()

            assertEquals(
                NavigationCommand.ReplaceFrom(SwapArgs::class, listOf(ErrorDialog), inclusive = false),
                commands.single().resolved()
            )
        }

    @Test
    fun anExpiredPaymentShowsTheErrorOnThePayFormInOneCommand() =
        runTest(dispatcher) {
            val commands = collectedCommands()
            val quote = quote(deadline = Clock.System.now() - 1.minutes, mode = SwapMode.EXACT_OUTPUT)
            selectedQuote.value = SwapQuoteData.Success(quote)

            assertTrue(guard()(proposal(quote)))
            runCurrent()

            assertEquals(
                NavigationCommand.ReplaceFrom(PayArgs::class, listOf(ErrorDialog), inclusive = false),
                commands.single().resolved()
            )
        }

    /** A proposal of the provider shown before another was picked is stopped the same way. */
    @Test
    fun aStaleProposalShowsTheErrorOnTheSwapFormInOneCommand() =
        runTest(dispatcher) {
            val commands = collectedCommands()
            val deadline = Clock.System.now() + 10.minutes
            selectedQuote.value =
                SwapQuoteData.Success(quote(deadline = deadline, provider = SwapProvider.MAYA, memo = "=:b:bc1"))

            assertTrue(guard()(proposal(quote(deadline = deadline))))
            runCurrent()

            assertEquals(
                NavigationCommand.ReplaceFrom(SwapArgs::class, listOf(ErrorDialog), inclusive = false),
                commands.single().resolved()
            )
        }

    private fun TestScope.collectedCommands(): List<BaseNavigationCommand> {
        val commands = mutableListOf<BaseNavigationCommand>()
        backgroundScope.launch { router.observePipeline().collect { commands += it } }
        runCurrent()
        return commands
    }

    /** The command the navigator executes for [this], with no screen on top for a custom command to decide on. */
    private fun BaseNavigationCommand.resolved(): NavigationCommand? =
        when (this) {
            is CustomNavigationCommand -> block(null)
            else -> assertIs<NavigationCommand>(this)
        }

    private fun guard() =
        ExpiredSwapQuoteGuardUseCase(
            navigateToErrorUseCase = NavigateToErrorUseCase(router),
            swapRepository = swapRepository,
            createSwapProposal = mockk(relaxed = true),
        )

    private fun quote(
        deadline: Instant,
        mode: SwapMode = SwapMode.EXACT_INPUT,
        provider: SwapProvider = SwapProvider.NEAR,
        memo: String? = null,
    ): SwapQuote =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = mode,
            amountIn = BigDecimal("100"),
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal.ONE,
            depositAddress = "deposit",
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = provider,
            depositMemo = memo,
            deadline = deadline
        )

    private suspend fun proposal(quote: SwapQuote): SwapTransactionProposal =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Unified.new(quote.depositAddress.address),
            amount = Zatoshi(100),
            memo = Memo(quote.depositMemo.orEmpty()),
            proposal = mockk<Proposal>(relaxed = true),
            quote = quote,
        )
}
