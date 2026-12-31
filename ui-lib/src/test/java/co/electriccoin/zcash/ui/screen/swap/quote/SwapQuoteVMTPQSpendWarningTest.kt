package co.electriccoin.zcash.ui.screen.swap.quote

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.ExactOutputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.gift.FakeGiftResources
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.TPQSpendWarningRepositoryImpl
import co.electriccoin.zcash.ui.common.usecase.CancelSwapQuoteUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.SubmitProposalUseCase
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The fallback of the PQ spending warning (MOB-2986) at the quote's Confirm: it shows when the real proposal spends PQ
 * transparent funds and the input screen did not warn for this transaction, and never a second time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteVMTPQSpendWarningTest {
    private val warnings = TPQSpendWarningRepositoryImpl()
    private val submitProposal = mockk<SubmitProposalUseCase>(relaxed = true)
    private val cancelSwapQuote = mockk<CancelSwapQuoteUseCase>(relaxed = true)
    private var onSubmitQuoteClick: () -> Unit = {}

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun confirmWarnsWhenTheProposalSpendsTPQFundsTheInputScreenDidNotWarnAbout() =
        runTest {
            val vm = vm(tpqDrawn = TPQ_DRAWN)

            onSubmitQuoteClick()

            val warning = assertNotNull(vm.tpqSpendingWarning.value)
            assertEquals(stringRes(R.string.pqSpend_warning_title_payment), warning.title)
            assertEquals(stringRes(R.string.pqSpend_warning_message_payment), warning.message)
            coVerify(exactly = 0) { submitProposal() }

            warning.primaryAction.onClick()

            assertNull(vm.tpqSpendingWarning.value)
            assertTrue(warnings.isWarned.value)
            coVerify(exactly = 0) { submitProposal() }

            advanceUntilIdle()

            coVerify(exactly = 1) { submitProposal() }
        }

    @Test
    fun aConfirmTapWhileTheWarningHidesDoesNotSubmitTwice() =
        runTest {
            val vm = vm(tpqDrawn = TPQ_DRAWN)

            onSubmitQuoteClick()
            assertNotNull(vm.tpqSpendingWarning.value).primaryAction.onClick()
            onSubmitQuoteClick()
            advanceUntilIdle()

            coVerify(exactly = 1) { submitProposal() }
        }

    @Test
    fun cancelKeepsTheQuoteAndSubmitsNothing() =
        runTest {
            val vm = vm(tpqDrawn = TPQ_DRAWN)

            onSubmitQuoteClick()
            assertNotNull(assertNotNull(vm.tpqSpendingWarning.value).secondaryAction).onClick()

            assertNull(vm.tpqSpendingWarning.value)
            assertFalse(warnings.isWarned.value)
            coVerify(exactly = 0) { submitProposal() }
            coVerify(exactly = 0) { cancelSwapQuote() }
        }

    @Test
    fun confirmDoesNotWarnAgainWhenTheInputScreenAlreadyDid() =
        runTest {
            warnings.setWarned(true)
            val vm = vm(tpqDrawn = TPQ_DRAWN)

            onSubmitQuoteClick()

            assertNull(vm.tpqSpendingWarning.value)
            coVerify(exactly = 1) { submitProposal() }
        }

    @Test
    fun confirmSubmitsRightAwayWhenTheProposalSpendsNoTPQFunds() =
        runTest {
            val vm = vm(tpqDrawn = 0L)

            onSubmitQuoteClick()

            assertNull(vm.tpqSpendingWarning.value)
            coVerify(exactly = 1) { submitProposal() }
        }

    private suspend fun TestScope.vm(tpqDrawn: Long): SwapQuoteVM {
        val quote = FakeSwapQuote(destinationAsset = SwapAssetTestFixture.asset(), mode = SwapMode.EXACT_OUTPUT)
        val proposal =
            ExactOutputSwapTransactionProposal(
                destination = WalletAddress.Unified.new(quote.depositAddress.address),
                amount = Zatoshi(1L),
                memo = Memo(""),
                proposal =
                    mockk<Proposal> {
                        every { amountDrawnFrom(any()) } returns Zatoshi(0L)
                        every { amountDrawnFrom(TransactionPool.TRANSPARENT) } returns Zatoshi(tpqDrawn)
                    },
                quote = quote,
            )
        val mapper =
            mockk<SwapQuoteVMMapper> {
                every { createState(any(), any(), any(), any(), any(), any()) } answers {
                    onSubmitQuoteClick = arg(3)
                    mockk(relaxed = true)
                }
            }
        val vm =
            SwapQuoteVM(
                observeProposal =
                    mockk<ObserveProposalUseCase> { every { observeNullable() } returns flowOf(proposal) },
                observeSelectedWalletAccount =
                    mockk<ObserveSelectedWalletAccountUseCase> {
                        every { require() } returns flowOf(mockk<WalletAccount>(relaxed = true))
                    },
                applicationStateProvider =
                    mockk<ApplicationStateProvider> { every { observeOnForeground() } returns emptyFlow() },
                swapRepository =
                    mockk<SwapAggregatorRepository>(relaxed = true) {
                        every { this@mockk.quote } returns MutableStateFlow(SwapQuoteData.Success(quote = quote))
                        every { quotes } returns MutableStateFlow(listOf(SwapQuoteData.Success(quote = quote)))
                    },
                cancelSwapQuote = cancelSwapQuote,
                cancelSwap = mockk(relaxed = true),
                swapQuoteSuccessMapper = mapper,
                submitProposal = submitProposal,
                selectSwapProvider = mockk(relaxed = true),
                createSwapProposal = mockk(relaxed = true) { coEvery { isBuilt(any()) } returns true },
                navigationRouter = mockk(relaxed = true),
                giftResources = FakeGiftResources,
                tpqSpendWarnings = warnings,
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
        return vm
    }
}

private const val TPQ_DRAWN = 5_000L
