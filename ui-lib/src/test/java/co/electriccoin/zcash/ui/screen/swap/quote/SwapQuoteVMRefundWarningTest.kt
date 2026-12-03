package co.electriccoin.zcash.ui.screen.swap.quote

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.provider.IsSwapRefundWarningDismissedStorageProvider
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.usecase.CancelSwapQuoteUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToSwapRefundWarningUseCase
import co.electriccoin.zcash.ui.common.usecase.REFUND_WARNING_DISMISS_DELAY_MS
import co.electriccoin.zcash.ui.common.usecase.SubmitProposalUseCase
import co.electriccoin.zcash.ui.screen.swap.refundwarning.SwapRefundWarningArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * The quote sheet's Confirm raises the sub-$300 refund warning for a NEAR quote of a swap from ZEC only, through
 * the real [NavigateToSwapRefundWarningUseCase]: Continue submits, Cancel stays on the quote, a Maya quote and a
 * dismissed warning submit straight away. One Confirm runs at a time, and leaving the quote, by Back or by its
 * expiry, cancels it.
 *
 * Runs under Robolectric for the same reason as [SwapQuoteVMTest]: the mapper resolves `FiatCurrency.USD.symbol`,
 * which needs real ICU currency data.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SwapQuoteVMRefundWarningTest {
    private val sdkAccount = Account.new(AccountUuid.new(ByteArray(16) { it.toByte() }))
    private val destinationAsset = SwapAssetTestFixture.asset(tokenTicker = "usdc", chainTicker = "eth")

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Confirm on a NEAR quote from ZEC under $300 raises the refund warning, and submits only after Continue. */
    @Test
    fun confirmOnASmallNearQuoteSubmitsOnlyAfterTheRefundWarningContinues() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()

            val args = gate.forwarded.single()
            assertEquals(SwapMode.EXACT_INPUT, args.mode)
            coVerify(exactly = 0) { submitProposal() }

            gate.useCase.onContinue(args, false)
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds)
            runCurrent()

            coVerify(exactly = 1) { submitProposal() }
        }

    /** Cancel on the refund warning leaves the user on the quote: nothing is submitted and the quote is kept. */
    @Test
    fun cancellingTheRefundWarningStaysOnTheQuote() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val cancelSwapQuote = mockk<CancelSwapQuoteUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    cancelSwapQuote = cancelSwapQuote,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()
            gate.useCase.onCancel(gate.forwarded.single())
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds)
            runCurrent()

            coVerify(exactly = 0) { submitProposal() }
            coVerify(exactly = 0) { cancelSwapQuote() }
            assertSteady(vm)
        }

    /** A second Confirm tap while the refund warning is open pushes no second sheet and submits once. */
    @Test
    fun aSecondConfirmWhileTheRefundWarningIsOpenIsDropped() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()
            confirmButton(vm).onClick()

            gate.useCase.onContinue(gate.forwarded.single(), false)
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds)
            runCurrent()

            coVerify(exactly = 1) { submitProposal() }
        }

    /** A NEAR quote without a USD amount cannot be priced, so the warning fails safe and is raised. */
    @Test
    fun confirmOnANearQuoteWithoutAUsdAmountRaisesTheRefundWarning() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit", amountInUsd = null)
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()

            assertEquals(1, gate.forwarded.size)
            coVerify(exactly = 0) { submitProposal() }
        }

    /** A Maya quote is never warned, however small: Confirm submits straight away. */
    @Test
    fun confirmOnAMayaQuoteSubmitsWithoutTheRefundWarning() =
        runTest {
            val gate = refundWarningGate()
            val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = mayaQuote,
                    proposal = proposal(mayaQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()

            assertTrue(gate.forwarded.isEmpty())
            coVerify(exactly = 1) { submitProposal() }
        }

    /** Once the warning was dismissed for good on Swap from ZEC, a small NEAR quote submits without it. */
    @Test
    fun aDismissedRefundWarningIsNotRaisedOnConfirm() =
        runTest {
            val gate = refundWarningGate(isDismissed = true)
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()

            assertTrue(gate.forwarded.isEmpty())
            coVerify(exactly = 1) { submitProposal() }
        }

    /**
     * A quote that expires while its refund warning is open, the app having been in the background, leaves the
     * quote: the pending warning resolves as cancelled, so a late Continue submits nothing and the next warning
     * opens again.
     */
    @Test
    fun anExpiryWhileTheRefundWarningIsOpenCancelsItAndLeavesTheQuote() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote =
                quote(
                    provider = SwapProvider.NEAR,
                    depositAddress = "near-deposit",
                    timestamp = Clock.System.now() - 4.minutes
                )
            val foreground = MutableSharedFlow<Unit>()
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val cancelSwapQuote = mockk<CancelSwapQuoteUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    cancelSwapQuote = cancelSwapQuote,
                    navigateToSwapRefundWarning = gate.useCase,
                    foreground = foreground
                )
            collect(vm)

            confirmButton(vm).onClick()
            val args = gate.forwarded.single()
            foreground.emit(Unit)

            coVerify(exactly = 1) { cancelSwapQuote() }

            gate.useCase.onContinue(args, false)
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds)
            runCurrent()

            coVerify(exactly = 0) { submitProposal() }

            backgroundScope.launch { gate.useCase.forSelectedQuote(nearQuote) }
            runCurrent()

            assertEquals(2, gate.forwarded.size)
        }

    /**
     * A Back while the refund warning animates out after its Continue leaves the quote and cancels the submit
     * waiting for it, so nothing is submitted against the cleared proposals.
     */
    @Test
    fun aBackDuringTheRefundWarningDismissDelayCancelsTheSubmit() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val cancelSwapQuote = mockk<CancelSwapQuoteUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    cancelSwapQuote = cancelSwapQuote,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()
            gate.useCase.onContinue(gate.forwarded.single(), false)
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds / 2)
            assertNotNull(vm.state.value).onBack()
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds)
            runCurrent()

            coVerify(exactly = 1) { cancelSwapQuote() }
            coVerify(exactly = 0) { submitProposal() }
        }

    /** A Confirm tap while the refund warning animates out after its Continue starts nothing: one submit only. */
    @Test
    fun aConfirmDuringTheRefundWarningDismissDelayIsIgnored() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()
            gate.useCase.onContinue(gate.forwarded.single(), false)
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds / 2)
            confirmButton(vm).onClick()
            advanceTimeBy(REFUND_WARNING_DISMISS_DELAY_MS.milliseconds)
            runCurrent()

            assertEquals(1, gate.forwarded.size)
            coVerify(exactly = 1) { submitProposal() }
        }

    /** A Confirm tap while the submit of an earlier one still runs is ignored, so the deposit is submitted once. */
    @Test
    fun aConfirmWhileTheSubmitRunsIsIgnored() =
        runTest {
            val gate = refundWarningGate()
            val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
            val submitted = CompletableDeferred<Unit>()
            val submitProposal = mockk<SubmitProposalUseCase>()
            coEvery { submitProposal() } coAnswers { submitted.await() }
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = mayaQuote,
                    proposal = proposal(mayaQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()
            confirmButton(vm).onClick()
            submitted.complete(Unit)
            runCurrent()

            coVerify(exactly = 1) { submitProposal() }

            confirmButton(vm).onClick()

            coVerify(exactly = 2) { submitProposal() }
        }

    /** After a Cancel on the refund warning, the next Confirm raises it again. */
    @Test
    fun aConfirmAfterACancelledRefundWarningRaisesItAgain() =
        runTest {
            val gate = refundWarningGate()
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    proposal = proposal(nearQuote),
                    submitProposal = submitProposal,
                    navigateToSwapRefundWarning = gate.useCase
                )
            collect(vm)

            confirmButton(vm).onClick()
            gate.useCase.onCancel(gate.forwarded.single())
            confirmButton(vm).onClick()

            assertEquals(2, gate.forwarded.size)
            coVerify(exactly = 0) { submitProposal() }
        }

    /**
     * The real refund warning gate over a router that records every warning sheet it is asked to show in
     * [forwarded]; the Swap from ZEC "don't show again" flag reads [isDismissed].
     */
    private class RefundWarningGate(
        isDismissed: Boolean
    ) {
        val forwarded = mutableListOf<SwapRefundWarningArgs>()
        val useCase =
            NavigateToSwapRefundWarningUseCase(
                navigationRouter =
                    mockk<NavigationRouter>(relaxed = true) {
                        every { forward(*anyVararg()) } answers {
                            (args[0] as Array<*>).filterIsInstance<SwapRefundWarningArgs>().forEach { forwarded += it }
                        }
                    },
                isSwapRefundWarningDismissed =
                    mockk<IsSwapRefundWarningDismissedStorageProvider>(relaxed = true) {
                        coEvery { get(SwapMode.EXACT_INPUT) } returns isDismissed
                    }
            )
    }

    private fun refundWarningGate(isDismissed: Boolean = false) = RefundWarningGate(isDismissed)

    private fun confirmButton(vm: SwapQuoteVM) = (assertNotNull(vm.state.value) as SwapQuoteState.Success).primaryButton

    private fun assertSteady(vm: SwapQuoteVM) {
        val button = confirmButton(vm)
        assertTrue(button.isEnabled)
        assertFalse(button.isLoading)
    }

    private fun quote(
        provider: SwapProvider,
        depositAddress: String,
        amountInUsd: BigDecimal? = BigDecimal("100"),
        timestamp: Instant = Clock.System.now(),
    ) = FakeSwapQuote(
        destinationAsset = destinationAsset,
        mode = SwapMode.EXACT_INPUT,
        provider = provider,
        depositAddress = DynamicSwapAddress(depositAddress),
        amountIn = BigDecimal("150"),
        amountInUsd = amountInUsd,
        timestamp = timestamp,
    )

    private suspend fun proposal(quote: FakeSwapQuote) =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Unified.new(quote.depositAddress.address),
            amount = Zatoshi(150),
            memo = Memo(""),
            proposal = mockk<Proposal>(relaxed = true),
            quote = quote,
        )

    @Suppress("LongParameterList")
    private fun vm(
        account: WalletAccount,
        shownQuote: FakeSwapQuote,
        proposal: ExactInputSwapTransactionProposal,
        submitProposal: SubmitProposalUseCase,
        navigateToSwapRefundWarning: NavigateToSwapRefundWarningUseCase,
        cancelSwapQuote: CancelSwapQuoteUseCase = mockk<CancelSwapQuoteUseCase>(relaxed = true),
        foreground: Flow<Unit> = emptyFlow(),
    ) = SwapQuoteVM(
        observeProposal = mockk { every { observeNullable() } returns flowOf(proposal) },
        observeSelectedWalletAccount = mockk { every { require() } returns flowOf(account) },
        applicationStateProvider =
            mockk<ApplicationStateProvider> { every { observeOnForeground() } returns foreground },
        swapRepository =
            mockk<SwapAggregatorRepository>(relaxed = true) {
                every { quote } returns MutableStateFlow(SwapQuoteData.Success(quote = shownQuote))
                every { quotes } returns MutableStateFlow(listOf(SwapQuoteData.Success(quote = shownQuote)))
            },
        cancelSwapQuote = cancelSwapQuote,
        cancelSwap = mockk(relaxed = true),
        swapQuoteSuccessMapper = SwapQuoteVMMapper(),
        submitProposal = submitProposal,
        selectSwapProvider = mockk(relaxed = true),
        createSwapProposal = mockk(relaxed = true) { coEvery { isBuilt(any()) } returns true },
        navigateToSwapRefundWarning = navigateToSwapRefundWarning,
        navigationRouter = mockk<NavigationRouter>(relaxed = true),
    )

    private fun zashi() =
        ZodlAccount(
            sdkAccount = sdkAccount,
            unifiedAddress = "u",
            transparentAddress = "t",
            saplingAddress = "s",
            orchardBalance = null,
            saplingBalance = null,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = true,
        )

    private fun TestScope.collect(vm: SwapQuoteVM) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
    }
}
