package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.TexUnsupportedOnKSException
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchType
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.SwapZecAddressSource
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.pay.MaxQuoteSizing
import co.electriccoin.zcash.ui.screen.swap.mismatch.SwapQuoteMismatchArgs
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import co.electriccoin.zcash.ui.screen.texunsupported.TEXUnsupportedArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Coverage of [RequestSwapQuoteUseCase]'s orchestration: for each public request method, both account
 * types on the proposal-creating paths and every failure branch (TEX-unsupported, insufficient-funds,
 * generic). Driven via the public methods with runBlocking — the use case manages its own dispatchers
 * (the NEAR data-source test uses the same pattern). Quote validation itself now lives in
 * [co.electriccoin.zcash.ui.common.repository.SwapRepository] and is covered by its test.
 *
 * Notes on cells deliberately not enumerated: flex input never creates a proposal, so it has no
 * account/failure cells; and a Zashi account never produces a TEX-unsupported error, so that cell is
 * meaningless.
 */
@Suppress("TooManyFunctions", "LargeClass")
class RequestSwapQuoteUseCaseTest {
    private val zec = SwapAssetTestFixture.zecAsset()
    private val btc = SwapAssetTestFixture.asset(tokenTicker = "btc", chainTicker = "btc")

    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)
    private val zashiProposalRepository = mockk<ZashiProposalRepository>(relaxed = true)
    private val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
    private val ledgerProposalPipeline = mockk<LedgerProposalPipeline>(relaxed = true)
    private val swapRepository = mockk<SwapAggregatorRepository>(relaxed = true)
    private val accountDataSource = mockk<AccountDataSource>()
    private val navigateToTooManyNotes =
        mockk<NavigateToTooManyNotesUseCase> { coEvery { this@mockk.invoke() } returns TooManyNotesOutcome.DISMISSED }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = StandardTestDispatcher()

    @OptIn(ExperimentalCoroutinesApi::class)
    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @OptIn(ExperimentalCoroutinesApi::class)
    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    // region requestExactInput — proposal happy + failures

    @Test
    fun exactInputZashiCreatesProposalAndForwards() =
        runBlocking {
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), zodl()).exactInput()
            coVerify { zashiProposalRepository.createExactInputSwapProposal(any(), any()) }
            assertForwardedToQuote()
        }

    @Test
    fun exactInputKeystoneCreatesProposalAndPcztAndForwards() =
        runBlocking {
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), keystone()).exactInput()
            coVerify { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) }
            coVerify { keystoneProposalRepository.createPCZTFromProposal() }
            assertForwardedToQuote()
        }

    @Test
    fun exactInputLedgerCreatesProposalAndPcztAndForwards() =
        runBlocking {
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), ledger()).exactInput()
            coVerify { ledgerProposalPipeline.createExactInputSwapProposal(any(), any()) }
            coVerify { ledgerProposalPipeline.createPCZTFromProposal() }
            assertForwardedToQuote()
        }

    @Test
    fun exactInputProposalOverTheBoundShowsTheTooManyNotesSheet() =
        runBlocking {
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                TransactionProposalNotCreatedException(
                    TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
                )
            val outcome = useCase(swapQuote(originAsset = zec, destinationAsset = btc), zodl()).exactInput()
            assertEquals(TooManyNotesOutcome.DISMISSED, outcome)
            coVerify(exactly = 1) { navigateToTooManyNotes() }
            verify(exactly = 0) { navigateToError(any(), any()) }
            verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
        }

    @Test
    fun exactOutputProposalOverTheBoundShowsTheTooManyNotesSheet() =
        runBlocking {
            coEvery { keystoneProposalRepository.createExactOutputSwapProposal(any(), any()) } throws
                TransactionProposalNotCreatedException(
                    TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
                )
            coEvery { navigateToTooManyNotes() } returns TooManyNotesOutcome.OK
            val outcome = useCase(exactOutputQuote(), keystone()).exactOutput()
            assertEquals(TooManyNotesOutcome.OK, outcome)
            coVerify(exactly = 1) { navigateToTooManyNotes() }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    @Test
    fun aQuoteThatReachesTheQuoteScreenReportsNoTooManyNotesOutcome() =
        runBlocking {
            val outcome = useCase(swapQuote(originAsset = zec, destinationAsset = btc), zodl()).exactInput()
            assertNull(outcome)
            coVerify(exactly = 0) { navigateToTooManyNotes() }
        }

    @Test
    fun exactInputZashiInsufficientFunds() =
        runBlocking {
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                InsufficientFundsException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), zodl()).exactInput()
            assertNavigatedToInsufficientFunds()
        }

    @Test
    fun exactInputKeystoneInsufficientFunds() =
        runBlocking {
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                InsufficientFundsException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), keystone()).exactInput()
            assertNavigatedToInsufficientFunds()
        }

    @Test
    fun exactInputLedgerInsufficientFundsClearsEveryRepository() =
        runBlocking {
            coEvery { ledgerProposalPipeline.createExactInputSwapProposal(any(), any()) } throws
                InsufficientFundsException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), ledger()).exactInput()
            assertNavigatedToInsufficientFunds()
            coVerify(exactly = 2) { ledgerProposalPipeline.clear() }
            coVerify(exactly = 2) { keystoneProposalRepository.clear() }
            coVerify(exactly = 2) { zashiProposalRepository.clear() }
        }

    @Test
    fun exactInputKeystoneTexUnsupported() =
        runBlocking {
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                TexUnsupportedOnKSException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), keystone()).exactInput()
            assertNavigatedToTexUnsupported()
        }

    @Test
    fun exactInputLedgerTexUnsupportedNamesTheLedgerInTheCopy() =
        runBlocking {
            coEvery { ledgerProposalPipeline.createExactInputSwapProposal(any(), any()) } throws
                TexUnsupportedOnKSException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), ledger()).exactInput()
            assertNavigatedToTexUnsupported(isLedger = true)
            coVerify(exactly = 2) { ledgerProposalPipeline.clear() }
        }

    @Test
    fun exactInputZashiGenericError() =
        runBlocking {
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws TestException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), zodl()).exactInput()
            assertNavigatedToError()
        }

    @Test
    fun exactInputKeystoneGenericError() =
        runBlocking {
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) } throws TestException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), keystone()).exactInput()
            assertNavigatedToError()
        }

    @Test
    fun exactInputLedgerGenericErrorClearsEveryRepository() =
        runBlocking {
            coEvery { ledgerProposalPipeline.createExactInputSwapProposal(any(), any()) } throws TestException()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), ledger()).exactInput()
            assertNavigatedToError()
            coVerify(exactly = 2) { ledgerProposalPipeline.clear() }
        }

    @Test
    fun exactInputRejectsNonIntegralProposalAmount() =
        runBlocking {
            // The zatoshi conversion happens before the account branch, so it is account-independent.
            useCase(swapQuote(originAsset = zec, destinationAsset = btc, amountIn = BigDecimal("100.5")), zodl())
                .exactInput()
            assertNavigatedToError()
        }

    /**
     * A Maya quote is paid like any other: the exact input goes to Maya's unified address with the swap memo as
     * the shielded memo, through each account type's own pipeline, and the quote screen opens once the
     * proposal exists, so Confirm never waits on a proposal that is never built.
     */
    @Test
    fun exactInputMayaQuoteBuildsTheMemoDepositOnZashi() =
        runBlocking {
            val send = slot<ZecSend>()
            useCase(mayaQuote(), zodl()).exactInput()
            coVerify { zashiProposalRepository.createExactInputSwapProposal(capture(send), any()) }
            assertMayaDeposit(send.captured)
            assertForwardedToQuote()
        }

    @Test
    fun exactInputMayaQuoteBuildsTheMemoDepositAndPcztOnKeystone() =
        runBlocking {
            val send = slot<ZecSend>()
            useCase(mayaQuote(), keystone()).exactInput()
            coVerify { keystoneProposalRepository.createExactInputSwapProposal(capture(send), any()) }
            coVerify { keystoneProposalRepository.createPCZTFromProposal() }
            assertMayaDeposit(send.captured)
            assertForwardedToQuote()
        }

    @Test
    fun exactInputMayaQuoteBuildsTheMemoDepositAndPcztOnLedger() =
        runBlocking {
            val send = slot<ZecSend>()
            useCase(mayaQuote(), ledger()).exactInput()
            coVerify { ledgerProposalPipeline.createExactInputSwapProposal(capture(send), any()) }
            coVerify { ledgerProposalPipeline.createPCZTFromProposal() }
            assertMayaDeposit(send.captured)
            assertForwardedToQuote()
        }

    /** Every proposal holder is cleared before the new proposal is built, so no stale proposal survives. */
    @Test
    fun everyProposalIsClearedBeforeTheNewOneIsBuilt() =
        runBlocking {
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), zodl()).exactInput()
            coVerifyOrder {
                ledgerProposalPipeline.clear()
                zashiProposalRepository.createExactInputSwapProposal(any(), any())
            }
            coVerify(exactly = 1) { keystoneProposalRepository.clear() }
        }

    /**
     * Every quote source asked resolves its own fresh shielded address of the account, so no two sources see the
     * same address; the use case requests none up front.
     */
    @Test
    fun everySourceGetsItsOwnFreshShieldedAddress() =
        runBlocking {
            val source = slot<SwapZecAddressSource>()
            useCase(swapQuote(originAsset = zec, destinationAsset = btc), zodl()).exactInput()
            verify {
                swapRepository.requestExactInputQuote(
                    amount = any(),
                    address = "destination",
                    refundAddress = capture(source),
                    destinationAsset = any(),
                    slippage = any()
                )
            }
            coVerify(exactly = 0) { accountDataSource.requestNextShieldedAddress() }
            coEvery { accountDataSource.requestNextShieldedAddress() } returnsMany listOf("ua-1", "ua-2")

            assertEquals("ua-1", source.captured())
            assertEquals("ua-2", source.captured())
        }

    /** A swap into ZEC asks NEAR alone, which resolves one fresh shielded address as its destination. */
    @Test
    fun aSwapIntoZecResolvesItsDestinationFromTheAccount() =
        runBlocking {
            val source = slot<SwapZecAddressSource>()
            useCase(flexQuote()).flex()
            verify {
                swapRepository.requestFlexInputIntoZec(
                    amount = any(),
                    refundAddress = "refund",
                    destinationAddress = capture(source),
                    originAsset = any(),
                    slippage = any()
                )
            }

            assertEquals("deposit", source.captured())
            coVerify(exactly = 1) { accountDataSource.requestNextShieldedAddress() }
        }

    // endregion
    // region requestExactOutput — proposal happy + failures

    @Test
    fun exactOutputZashiCreatesProposalAndForwards() =
        runBlocking {
            useCase(exactOutputQuote(), zodl()).exactOutput()
            coVerify { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputRevisedAmountIsQuotedOnceMoreAndThatQuoteProceeds() =
        runBlocking {
            val revisions = mutableListOf<SwapQuote>()
            useCase(exactOutputQuote(), zodl())
                .requestExactOutput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { true },
                    reviseAmount = {
                        revisions += it
                        BigDecimal("0.9")
                    }
                )

            assertEquals(1, revisions.size)
            verify(exactly = 1) { swapRepository.clearQuote() }
            verify(exactly = 1) {
                swapRepository.requestExactOutputQuote(BigDecimal("1"), any(), any(), any(), any())
            }
            verify(exactly = 1) {
                swapRepository.requestExactOutputQuote(BigDecimal("0.9"), any(), any(), any(), any())
            }
            coVerify(exactly = 1) { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputRevisedQuoteThatIsNotAcceptableStopsWithoutAProposalOrNavigation() =
        runBlocking {
            val checked = mutableListOf<SwapQuote>()
            useCase(exactOutputQuote(), zodl())
                .requestExactOutput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { true },
                    reviseAmount = { BigDecimal("0.9") },
                    isRevisedQuoteAcceptable = {
                        checked += it
                        false
                    }
                )

            assertEquals(1, checked.size)
            // Once for the revision, once more to drop the rejected re-quote
            verify(exactly = 2) { swapRepository.clearQuote() }
            coVerify(exactly = 0) { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
            verify(exactly = 0) { navigationRouter.forward(InsufficientFundsArgs) }
        }

    @Test
    fun exactOutputRevisedQuoteThatIsAcceptableProceeds() =
        runBlocking {
            useCase(exactOutputQuote(), zodl())
                .requestExactOutput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { true },
                    reviseAmount = { BigDecimal("0.9") },
                    isRevisedQuoteAcceptable = { true }
                )

            coVerify(exactly = 1) { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputIsRevisedAgainUntilTheQuoteIsKeptOrTheLimitIsReached() =
        runBlocking {
            val amounts = ArrayDeque(listOf(BigDecimal("0.9"), BigDecimal("0.8"), null))
            val checked = mutableListOf<SwapQuote>()
            useCase(exactOutputQuote(), zodl())
                .requestExactOutput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { true },
                    reviseAmount = { amounts.removeFirst() },
                    isRevisedQuoteAcceptable = {
                        checked += it
                        true
                    },
                    maxRevisions = 3
                )

            // 1.0 -> revised to 0.9 -> revised to 0.8 -> kept: three requests, the kept quote proceeds
            verify(exactly = 1) { swapRepository.requestExactOutputQuote(BigDecimal("1"), any(), any(), any(), any()) }
            verify(exactly = 1) {
                swapRepository.requestExactOutputQuote(BigDecimal("0.9"), any(), any(), any(), any())
            }
            verify(exactly = 1) {
                swapRepository.requestExactOutputQuote(BigDecimal("0.8"), any(), any(), any(), any())
            }
            assertEquals(1, checked.size)
            // the quote is dropped before each of the two re-requests
            verify(exactly = 2) { swapRepository.clearQuote() }
            coVerify(exactly = 1) { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputNeverRevisesMoreOftenThanAllowedAndChecksTheLastQuote() =
        runBlocking {
            var revisions = 0
            val checked = mutableListOf<SwapQuote>()
            useCase(exactOutputQuote(), zodl())
                .requestExactOutput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { true },
                    reviseAmount = { BigDecimal("0.9").subtract(BigDecimal(revisions++).movePointLeft(1)) },
                    isRevisedQuoteAcceptable = {
                        checked += it
                        false
                    },
                    maxRevisions = 2
                )

            assertEquals(2, revisions)
            assertEquals(1, checked.size)
            // two re-requests, plus once more to drop the quote that was not acceptable
            verify(exactly = 3) { swapRepository.clearQuote() }
            coVerify(exactly = 0) { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
        }

    @Test
    fun exactOutputChecksTheRevisionAcceptanceOnceAfterTheLastAllowedRevisionAndProceeds() =
        runBlocking {
            var revisions = 0
            var checks = 0
            useCase(exactOutputQuote(), zodl())
                .requestExactOutput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { true },
                    reviseAmount = { BigDecimal("0.9").subtract(BigDecimal(revisions++).movePointLeft(1)) },
                    isRevisedQuoteAcceptable = {
                        checks++
                        true
                    },
                    maxRevisions = MaxQuoteSizing.MAX_REVISIONS
                )

            assertEquals(MaxQuoteSizing.MAX_REVISIONS, revisions)
            assertEquals(1, checks)
            coVerify(exactly = 1) { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputKeptAmountNeverChecksTheRevisionAcceptance() =
        runBlocking {
            var checks = 0
            useCase(exactOutputQuote(), zodl())
                .requestExactOutput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { true },
                    isRevisedQuoteAcceptable = {
                        checks++
                        false
                    }
                )

            assertEquals(0, checks)
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputKeptAmountIsQuotedOnce() =
        runBlocking {
            useCase(exactOutputQuote(), zodl()).exactOutput()

            verify(exactly = 1) { swapRepository.requestExactOutputQuote(any(), any(), any(), any(), any()) }
            verify(exactly = 0) { swapRepository.clearQuote() }
        }

    @Test
    fun exactOutputKeystoneCreatesProposalAndPcztAndForwards() =
        runBlocking {
            useCase(exactOutputQuote(), keystone()).exactOutput()
            coVerify { keystoneProposalRepository.createExactOutputSwapProposal(any(), any()) }
            coVerify { keystoneProposalRepository.createPCZTFromProposal() }
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputLedgerCreatesProposalAndPcztAndForwards() =
        runBlocking {
            useCase(exactOutputQuote(), ledger()).exactOutput()
            coVerify { ledgerProposalPipeline.createExactOutputSwapProposal(any(), any()) }
            coVerify { ledgerProposalPipeline.createPCZTFromProposal() }
            assertForwardedToQuote()
        }

    @Test
    fun exactOutputZashiInsufficientFunds() =
        runBlocking {
            coEvery { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) } throws
                InsufficientFundsException()
            useCase(exactOutputQuote(), zodl()).exactOutput()
            assertNavigatedToInsufficientFunds()
        }

    @Test
    fun exactOutputKeystoneInsufficientFunds() =
        runBlocking {
            coEvery { keystoneProposalRepository.createExactOutputSwapProposal(any(), any()) } throws
                InsufficientFundsException()
            useCase(exactOutputQuote(), keystone()).exactOutput()
            assertNavigatedToInsufficientFunds()
        }

    @Test
    fun exactOutputKeystoneTexUnsupported() =
        runBlocking {
            coEvery { keystoneProposalRepository.createExactOutputSwapProposal(any(), any()) } throws
                TexUnsupportedOnKSException()
            useCase(exactOutputQuote(), keystone()).exactOutput()
            assertNavigatedToTexUnsupported()
        }

    @Test
    fun exactOutputZashiGenericError() =
        runBlocking {
            coEvery { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) } throws TestException()
            useCase(exactOutputQuote(), zodl()).exactOutput()
            assertNavigatedToError()
        }

    @Test
    fun exactOutputKeystoneGenericError() =
        runBlocking {
            coEvery { keystoneProposalRepository.createExactOutputSwapProposal(any(), any()) } throws TestException()
            useCase(exactOutputQuote(), keystone()).exactOutput()
            assertNavigatedToError()
        }

    @Test
    fun exactOutputRejectsNonIntegralProposalAmount() =
        runBlocking {
            useCase(exactOutputQuote(amountIn = BigDecimal("100.5")), zodl()).exactOutput()
            assertNavigatedToError()
        }

    // endregion
    // region requestFlexInputIntoZec — happy (no proposal, no account branch)

    @Test
    fun flexForwardsWithoutCreatingAProposal() =
        runBlocking {
            useCase(flexQuote()).flex()
            coVerify(exactly = 0) { zashiProposalRepository.createExactInputSwapProposal(any(), any()) }
            coVerify(exactly = 0) { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) }
            assertForwardedToQuote()
        }

    /**
     * Flex-input quotes never reach [RequestSwapQuoteUseCase.createProposal] through the public
     * flex entry point (it never asks for one), but a Ledger account's branch still guards against
     * one arriving with `createProposal = true` by throwing - the same defensive arm proposal
     * creation has always had for Keystone and Zashi.
     */
    @Test
    fun aFlexModeQuoteOnLedgerWithProposalCreationRequestedThrowsAndClearsEveryRepository() =
        runBlocking {
            useCase(flexQuote(), ledger()).exactInput()
            assertNavigatedToError()
            coVerify(exactly = 0) { ledgerProposalPipeline.createExactInputSwapProposal(any(), any()) }
            coVerify(exactly = 2) { ledgerProposalPipeline.clear() }
            coVerify(exactly = 2) { keystoneProposalRepository.clear() }
            coVerify(exactly = 2) { zashiProposalRepository.clear() }
        }

    @Test
    fun exactInputMismatchOpensTheMismatchSheetInsteadOfTheQuote() =
        runBlocking {
            useCase(mismatchError(SwapMode.EXACT_INPUT, SwapQuoteMismatchType.REQUESTED_AMOUNT)).exactInput()

            verify(exactly = 1) { swapRepository.clearQuote() }
            verify {
                navigationRouter.forward(
                    match<SwapQuoteMismatchArgs> {
                        it.mismatchType == SwapQuoteMismatchType.REQUESTED_AMOUNT &&
                            it.mode == SwapMode.EXACT_INPUT &&
                            it.provider == "near" &&
                            it.originTokenTicker == zec.tokenTicker &&
                            it.originChainTicker == zec.chainTicker &&
                            it.destinationTokenTicker == btc.tokenTicker &&
                            it.destinationChainTicker == btc.chainTicker &&
                            it.depositAddress == "deposit-address"
                    }
                )
            }
            verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    @Test
    fun flexInputMismatchReportsTheSelectedAssetAsTheOrigin() =
        runBlocking {
            useCase(
                mismatchError(
                    mode = SwapMode.FLEX_INPUT,
                    type = SwapQuoteMismatchType.REFUND_ADDRESS,
                    origin = btc,
                    destination = zec
                )
            ).flex()

            verify {
                navigationRouter.forward(
                    match<SwapQuoteMismatchArgs> {
                        it.mismatchType == SwapQuoteMismatchType.REFUND_ADDRESS &&
                            it.originTokenTicker == btc.tokenTicker &&
                            it.destinationTokenTicker == zec.tokenTicker
                    }
                )
            }
            verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
        }

    /**
     * With the cancel sheet up there is nowhere to navigate, so the rejection stays in the repository's
     * quote — exactly like every other quote error — and surfaces once the sheet is dismissed.
     */
    @Test
    fun mismatchErrorIsKeptWhenTheSwapScreenIsGone() =
        runBlocking {
            useCase(mismatchError(SwapMode.EXACT_INPUT, SwapQuoteMismatchType.SWAP_TYPE))
                .requestExactInput(
                    amount = BigDecimal("1"),
                    address = "destination",
                    selectedAsset = btc,
                    slippage = BigDecimal("2"),
                    canNavigateToSwapQuote = { false }
                )

            verify(exactly = 0) { swapRepository.clearQuote() }
            verify(exactly = 0) { navigationRouter.forward(ofType<SwapQuoteMismatchArgs>()) }
        }

    /**
     * Only a rejection carrying the report context opens the mismatch sheet. One without it cannot be
     * built by the repository, so reaching this would be a routing bug: the request falls back to the
     * generic quote-error path instead of the sheet, and the rejection is reported to crash monitoring.
     */
    @Test
    fun mismatchWithoutReportContextFallsBackToTheGenericQuoteError() =
        runBlocking {
            useCase(
                SwapQuoteData.Error(
                    mode = SwapMode.EXACT_INPUT,
                    exception =
                        SwapQuoteMismatchException.Rejected(
                            type = SwapQuoteMismatchType.SWAP_TYPE,
                            message = "mismatch"
                        )
                )
            ).exactInput()

            verify(exactly = 0) { navigationRouter.forward(ofType<SwapQuoteMismatchArgs>()) }
            verify { navigationRouter.forward(SwapQuoteArgs) }
        }

    /** A plain quote failure is surfaced by the swap screen itself, not by the mismatch sheet. */
    @Test
    fun nonMismatchQuoteErrorsStillFollowTheOldPath() =
        runBlocking {
            useCase(SwapQuoteData.Error(SwapMode.EXACT_INPUT, TestException())).exactInput()

            verify(exactly = 0) { navigationRouter.forward(ofType<SwapQuoteMismatchArgs>()) }
            verify { navigationRouter.forward(SwapQuoteArgs) }
        }

    // endregion
    // region helpers

    private fun mismatchError(
        mode: SwapMode,
        type: SwapQuoteMismatchType,
        origin: SwapAsset = zec,
        destination: SwapAsset = btc
    ) = SwapQuoteData.Error(
        mode = mode,
        exception =
            SwapQuoteMismatchException.Reported(
                type = type,
                message = "mismatch",
                depositAddress = "deposit-address",
                provider = "near",
                originAsset = origin,
                destinationAsset = destination
            )
    )

    private fun assertForwardedToQuote() {
        verify { navigationRouter.forward(SwapQuoteArgs) }
        verify(exactly = 0) { navigateToError(any(), any()) }
    }

    private fun assertNavigatedToError() {
        verify { navigateToError(any(), any()) }
        verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
    }

    private fun assertNavigatedToInsufficientFunds() {
        verify { navigationRouter.forward(InsufficientFundsArgs) }
        verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
    }

    private fun assertNavigatedToTexUnsupported(isLedger: Boolean = false) {
        verify { navigationRouter.forward(TEXUnsupportedArgs(isLedger = isLedger)) }
        verify(exactly = 0) { navigationRouter.forward(SwapQuoteArgs) }
    }

    private fun zodl(): WalletAccount = mockk<ZodlAccount> { every { isSpendable } returns true }

    private fun keystone(): WalletAccount = mockk<KeystoneAccount> { every { isSpendable } returns true }

    private fun ledger(): WalletAccount = mockk<LedgerAccount> { every { isSpendable } returns true }

    private suspend fun RequestSwapQuoteUseCase.exactInput(selectedAsset: SwapAsset = btc) =
        requestExactInput(
            amount = BigDecimal("1"),
            address = "destination",
            selectedAsset = selectedAsset,
            slippage = BigDecimal("2"),
            canNavigateToSwapQuote = { true }
        )

    private suspend fun RequestSwapQuoteUseCase.exactOutput(selectedAsset: SwapAsset = btc) =
        requestExactOutput(
            amount = BigDecimal("1"),
            address = "destination",
            selectedAsset = selectedAsset,
            slippage = BigDecimal("2"),
            canNavigateToSwapQuote = { true }
        )

    private suspend fun RequestSwapQuoteUseCase.flex(selectedAsset: SwapAsset = btc) =
        requestFlexInputIntoZec(
            amount = BigDecimal("1"),
            refundAddress = "refund",
            selectedAsset = selectedAsset,
            slippage = BigDecimal("2"),
            canNavigateToSwapQuote = { true }
        )

    private suspend fun useCase(
        swapQuote: SwapQuote,
        selectedAccount: WalletAccount = zodl()
    ): RequestSwapQuoteUseCase = useCase(SwapQuoteData.Success(swapQuote), selectedAccount)

    private suspend fun useCase(
        quoteData: SwapQuoteData,
        selectedAccount: WalletAccount = zodl()
    ): RequestSwapQuoteUseCase {
        every { swapRepository.quote } returns MutableStateFlow(quoteData)
        every { swapRepository.assets } returns
            MutableStateFlow(SwapAssetsData(data = listOf(btc), zecAsset = zec))

        val shieldedAddress = "deposit"
        val synchronizer =
            mockk<Synchronizer> {
                coEvery { validateAddress(any()) } returns AddressType.Unified
                coEvery { isTPQAddress(any()) } returns false
            }
        val synchronizerProvider = mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns synchronizer }
        coEvery { accountDataSource.requestNextShieldedAddress() } returns shieldedAddress
        coEvery { accountDataSource.getSelectedAccount() } returns selectedAccount
        return RequestSwapQuoteUseCase(
            navigationRouter = navigationRouter,
            swapRepository = swapRepository,
            accountDataSource = accountDataSource,
            createSwapProposal =
                createSwapProposalUseCase(
                    swapRepository = swapRepository,
                    navigationRouter = navigationRouter,
                    navigateToErrorUseCase = navigateToError,
                    zashiProposalRepository = zashiProposalRepository,
                    keystoneProposalRepository = keystoneProposalRepository,
                    ledgerProposalPipeline = ledgerProposalPipeline,
                    accountDataSource = accountDataSource,
                    synchronizerProvider = synchronizerProvider,
                    navigateToTooManyNotes = navigateToTooManyNotes
                )
        )
    }

    /** A valid exact-input quote (ZEC -> btc) unless overridden to trip a specific check. */
    @Suppress("LongParameterList")
    private fun swapQuote(
        originAsset: SwapAsset,
        destinationAsset: SwapAsset,
        amountInFormatted: BigDecimal = BigDecimal("1"),
        amountOutFormatted: BigDecimal = BigDecimal("1"),
        amountIn: BigDecimal = BigDecimal("100"),
        mode: SwapMode = SwapMode.EXACT_INPUT,
        depositAddress: String = "deposit",
        destinationAddress: String = "destination",
        refundAddress: String = "deposit"
    ): SwapQuote =
        // A hand-written fake, not a mock: mockk hangs when a stubbed member returns a @JvmInline
        // value class, and every SwapAddress implementation (DynamicSwapAddress, ...) is one.
        FakeSwapQuote(
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            mode = mode,
            amountIn = amountIn,
            amountInFormatted = amountInFormatted,
            amountOutFormatted = amountOutFormatted,
            depositAddress = depositAddress,
            destinationAddress = destinationAddress,
            refundAddress = refundAddress
        )

    /** A valid exact-output quote (ZEC -> btc, EXACT_OUTPUT mode). */
    private fun exactOutputQuote(
        originAsset: SwapAsset = zec,
        destinationAsset: SwapAsset = btc,
        amountOutFormatted: BigDecimal = BigDecimal("1"),
        amountIn: BigDecimal = BigDecimal("100"),
        destinationAddress: String = "destination",
        refundAddress: String = "deposit"
    ): SwapQuote =
        swapQuote(
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            amountOutFormatted = amountOutFormatted,
            amountIn = amountIn,
            mode = SwapMode.EXACT_OUTPUT,
            destinationAddress = destinationAddress,
            refundAddress = refundAddress
        )

    /** A valid flex-input quote (btc -> ZEC): selected asset is the origin, ZEC is the destination. */
    private fun flexQuote(
        originAsset: SwapAsset = btc,
        destinationAsset: SwapAsset = zec,
        amountInFormatted: BigDecimal = BigDecimal("1"),
        refundAddress: String = "refund",
        destinationAddress: String = "deposit"
    ): SwapQuote =
        swapQuote(
            originAsset = originAsset,
            destinationAsset = destinationAsset,
            amountInFormatted = amountInFormatted,
            mode = SwapMode.FLEX_INPUT,
            refundAddress = refundAddress,
            destinationAddress = destinationAddress
        )

    private fun mayaQuote(): SwapQuote =
        FakeSwapQuote(
            originAsset = zec,
            destinationAsset = btc,
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal("100"),
            amountInFormatted = BigDecimal("1"),
            amountOutFormatted = BigDecimal("1"),
            depositAddress = MAYA_UA,
            destinationAddress = "destination",
            refundAddress = "deposit",
            provider = SwapProvider.MAYA,
            depositMemo = MAYA_MEMO
        )

    private fun assertMayaDeposit(send: ZecSend) {
        assertEquals(MAYA_UA, send.destination.address)
        assertIs<WalletAddress.Unified>(send.destination)
        assertEquals(Zatoshi(100), send.amount)
        assertEquals(MAYA_MEMO, send.memo.value)
    }

    private class TestException : Exception()

    // endregion
}

private const val MAYA_UA = "u1mayavault"

private const val MAYA_MEMO = "=:b:bc1qdest/deposit:714956/3/0:_/nc:15/0"
