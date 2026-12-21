package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.TexUnsupportedOnKSException
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.datasource.pays
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.LedgerMemoNoteDepositException
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.FakeSwapRepository
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.ErrorDialog
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsArgs
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * iOS parity (zodl-ios-private #310): when the deposit of the selected quote cannot be built, that quote is dropped
 * and the next-best one is built; the failure shows only when no quote can be built, with too many notes ahead of
 * insufficient funds and insufficient funds ahead of any other failure. A build whose quote round ended before it
 * finished is dropped together with its fallback, so neither lands in the round that replaced it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapDepositFallbackTest {
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private val near = FakeSwapRepository(listOf(SwapProvider.NEAR))
    private val maya = FakeSwapRepository(listOf(SwapProvider.MAYA))
    private val aggregator = SwapAggregatorRepositoryImpl(sources = listOf(near, maya), scope = scope)

    private val nearQuote = quote(SwapProvider.NEAR, amountOut = "5")
    private val mayaQuote = quote(SwapProvider.MAYA, amountOut = "10")

    private val zashiProposal = MutableStateFlow<TransactionProposal?>(null)
    private val zashiProposalRepository =
        mockk<ZashiProposalRepository>(relaxed = true) {
            every { transactionProposal } returns zashiProposal
            every { clear() } answers { zashiProposal.value = null }
            coEvery { createExactInputSwapProposal(any(), any()) } coAnswers {
                proposalOf(secondArg()).also { zashiProposal.value = it }
            }
        }
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true)
    private val navigateToTooManyNotes =
        mockk<NavigateToTooManyNotesUseCase> {
            coEvery { this@mockk() } returns TooManyNotesOutcome.DISMISSED
            every { requestOnSwapForm() } returns Unit
        }
    private var account: WalletAccount = mockk<ZodlAccount> { every { isSpendable } returns true }
    private val accountDataSource = mockk<AccountDataSource> { coEvery { getSelectedAccount() } answers { account } }
    private val keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true)
    private val ledgerProposalPipeline = mockk<LedgerProposalPipeline>(relaxed = true)
    private val walletSynchronizer =
        mockk<Synchronizer> {
            coEvery { validateAddress(any()) } returns AddressType.Unified
            coEvery { isTPQAddress(any()) } returns false
        }

    private val useCase = useCase(aggregator)

    private fun useCase(swapRepository: SwapAggregatorRepository) =
        createSwapProposalUseCase(
            swapRepository = swapRepository,
            navigationRouter = navigationRouter,
            navigateToErrorUseCase = navigateToError,
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = keystoneProposalRepository,
            ledgerProposalPipeline = ledgerProposalPipeline,
            accountDataSource = accountDataSource,
            synchronizerProvider =
                mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns walletSynchronizer },
            navigateToTooManyNotes = navigateToTooManyNotes
        )

    @AfterTest
    fun tearDown() = scope.cancel()

    /**
     * Maya's quote is the better one but the balance cannot cover its deposit: NEAR's deposit is built instead, the
     * quote screen opens on NEAR's quote, the only one left to compare, and no failure shows.
     */
    @Test
    fun aDepositThatCannotBeBuiltFallsBackToTheNextBestQuote() =
        runBlocking {
            givenQuotes()
            givenBuildFails(SwapProvider.MAYA, InsufficientFundsException())

            val outcome = useCase.build(mayaQuote)

            assertEquals(SwapProposalOutcome.Built, outcome)
            assertShown(nearQuote)
            assertEquals(listOf(nearQuote), successQuotes())
            assertTrue(useCase.isBuilt(nearQuote))
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
            assertEquals(0, near.clearQuoteCallCount + maya.clearQuoteCallCount)
        }

    /**
     * The user picked Maya on the open quote screen and its deposit cannot be built: the screen stays open on NEAR's
     * quote, which is built and selected, so Confirm pays the quote it shows.
     */
    @Test
    fun aFailedSwitchUnderTheOpenQuoteScreenFallsBackWithoutClosingIt() =
        runBlocking {
            givenQuotes(
                near = quote(SwapProvider.NEAR, amountOut = "10"),
                maya = quote(SwapProvider.MAYA, amountOut = "5")
            )
            aggregator.selectProvider(SwapProvider.MAYA)
            givenBuildFails(SwapProvider.MAYA, IllegalStateException("maya"))

            val outcome = useCase.build(shownQuote(), isQuoteScreenOpen = true)

            assertEquals(SwapProposalOutcome.Built, outcome)
            val shown = shownQuote()
            assertEquals(SwapProvider.NEAR, shown.provider)
            assertTrue(useCase.isBuilt(shown))
            assertTrue((zashiProposal.value as ExactInputSwapTransactionProposal).pays(shown))
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /** Neither deposit can be built: insufficient funds shows, whichever quote failed with it. */
    @Test
    fun insufficientFundsWinsOverAnyOtherFailureOnceNoQuoteCanBeBuilt() =
        runBlocking {
            givenQuotes()
            givenBuildFails(SwapProvider.MAYA, InsufficientFundsException())
            givenBuildFails(SwapProvider.NEAR, IllegalStateException("near"))

            val outcome = useCase.build(mayaQuote)

            assertEquals(SwapProposalOutcome.Failed, outcome)
            verify(exactly = 1) { navigationRouter.forward(InsufficientFundsArgs) }
            verify(exactly = 0) { navigateToError(any(), any()) }
            assertNull(zashiProposal.value)
            assertNull(aggregator.quote.first())
        }

    /** A deposit too large for one transaction shows the too-many-notes sheet ahead of insufficient funds. */
    @Test
    fun tooManyNotesWinsOverInsufficientFundsOnceNoQuoteCanBeBuilt() =
        runBlocking {
            givenQuotes()
            givenBuildFails(SwapProvider.MAYA, InsufficientFundsException())
            givenBuildFails(SwapProvider.NEAR, tooLarge())

            val outcome = useCase.build(mayaQuote)

            assertEquals(SwapProposalOutcome.TooManyNotes(TooManyNotesOutcome.DISMISSED), outcome)
            coVerify(exactly = 1) { navigateToTooManyNotes() }
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /**
     * The too-many-notes sheet waits for the user's answer once the build has let go of its lock, so a build started
     * meanwhile is not held up by the open sheet.
     */
    @Test
    fun theTooManyNotesSheetDoesNotHoldUpTheNextBuild() =
        runBlocking {
            givenQuotes()
            givenBuildFails(SwapProvider.MAYA, tooLarge())
            givenBuildFails(SwapProvider.NEAR, tooLarge())
            val sheetShown = CompletableDeferred<Unit>()
            val answer = CompletableDeferred<TooManyNotesOutcome>()
            coEvery { navigateToTooManyNotes() } coAnswers {
                sheetShown.complete(Unit)
                answer.await()
            }

            val failed = async { useCase.build(mayaQuote) }
            sheetShown.await()
            givenQuotes()
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } coAnswers {
                proposalOf(secondArg()).also { zashiProposal.value = it }
            }

            assertEquals(SwapProposalOutcome.Built, useCase.build(nearQuote))
            answer.complete(TooManyNotesOutcome.OK)
            assertEquals(SwapProposalOutcome.TooManyNotes(TooManyNotesOutcome.OK), failed.await())
        }

    /** With three quotes, the deposits are tried from the best "You get" down. */
    @Test
    fun aFallbackTriesTheQuotesFromTheBestDown() =
        runBlocking {
            val flashnet = FakeSwapRepository(listOf(SwapProvider.FLASHNET))
            val threeSources = SwapAggregatorRepositoryImpl(sources = listOf(near, maya, flashnet), scope = scope)
            val flashnetQuote = quote(SwapProvider.FLASHNET, amountOut = "7")
            givenQuotes()
            flashnet.quoteFlow.value = SwapQuoteData.Success(flashnetQuote)
            givenBuildFails(SwapProvider.MAYA, InsufficientFundsException())
            givenBuildFails(SwapProvider.FLASHNET, IllegalStateException("flashnet"))

            assertEquals(SwapProposalOutcome.Built, useCase(threeSources).build(mayaQuote))

            coVerifyOrder {
                zashiProposalRepository.createExactInputSwapProposal(any(), mayaQuote)
                zashiProposalRepository.createExactInputSwapProposal(any(), flashnetQuote)
                zashiProposalRepository.createExactInputSwapProposal(any(), nearQuote)
            }
            assertEquals(nearQuote, (threeSources.quote.first() as SwapQuoteData.Success).quote)
        }

    /** NEAR wins a tie, so its deposit is built first and Maya's only when NEAR's cannot be. */
    @Test
    fun nearWinsATieAndMayaIsItsFallback() =
        runBlocking {
            val tiedNear = quote(SwapProvider.NEAR, amountOut = "10")
            givenQuotes(near = tiedNear)
            assertShown(tiedNear)
            givenBuildFails(SwapProvider.NEAR, IllegalStateException("near"))

            assertEquals(SwapProposalOutcome.Built, useCase.build(shownQuote()))

            coVerifyOrder {
                zashiProposalRepository.createExactInputSwapProposal(any(), tiedNear)
                zashiProposalRepository.createExactInputSwapProposal(any(), mayaQuote)
            }
            assertShown(mayaQuote)
        }

    /**
     * A Keystone account cannot pay NEAR's TEX deposit address: Maya's two-output deposit, which pays a transparent
     * vault, is built with its PCZT instead and no TEX-unsupported screen shows.
     */
    @Test
    fun aKeystoneAccountFallsBackFromNearsTexDepositToMaya() =
        runBlocking {
            account = mockk<KeystoneAccount> { every { isSpendable } returns true }
            val mayaMemoNote =
                FakeSwapQuote(
                    originAsset = SwapAssetTestFixture.zecAsset(),
                    destinationAsset = SwapAssetTestFixture.asset(),
                    mode = SwapMode.EXACT_INPUT,
                    amountIn = BigDecimal(MEMO_NOTE_AMOUNT),
                    amountInFormatted = BigDecimal("0.002"),
                    amountOutFormatted = BigDecimal("5"),
                    depositAddress = VAULT,
                    destinationAddress = "destination",
                    refundAddress = "refund",
                    provider = SwapProvider.MAYA,
                    depositMemo = MEMO,
                    depositMemoAddress = MAYA_UA
                )
            val texNear = quote(SwapProvider.NEAR, amountOut = "10")
            givenQuotes(near = texNear, maya = mayaMemoNote)
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), texNear) } throws
                TexUnsupportedOnKSException()

            assertEquals(SwapProposalOutcome.Built, useCase.build(texNear))

            coVerifyOrder {
                keystoneProposalRepository.createExactInputSwapProposal(any(), texNear)
                keystoneProposalRepository.createExactInputMemoNoteSwapProposal(any(), mayaMemoNote)
                keystoneProposalRepository.createPCZTFromProposal()
            }
            assertShown(mayaMemoNote)
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
        }

    /**
     * A Ledger never shows Maya's zero-valued memo note, which carries where the swap pays out: Maya's better quote
     * is skipped before its pipeline is asked for anything, and NEAR's deposit is built with its PCZT instead.
     */
    @Test
    fun aLedgerAccountSkipsTheMemoNoteQuoteForTheNextBestOne() =
        runBlocking {
            account = mockk<LedgerAccount> { every { isSpendable } returns true }
            givenQuotes(maya = memoNoteQuote())

            assertEquals(SwapProposalOutcome.Built, useCase.build(shownQuote()))

            coVerifyOrder {
                ledgerProposalPipeline.createExactInputSwapProposal(any(), nearQuote)
                ledgerProposalPipeline.createPCZTFromProposal()
            }
            assertShown(nearQuote)
            assertEquals(listOf(nearQuote), successQuotes())
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /** Every other account still takes Maya's better memo note quote. */
    @Test
    fun aZodlAccountStillBuildsTheMemoNoteQuote() =
        runBlocking {
            val mayaMemoNote = memoNoteQuote()
            givenQuotes(maya = mayaMemoNote)
            assertShown(mayaMemoNote)

            assertEquals(SwapProposalOutcome.Built, useCase.build(mayaMemoNote))

            coVerify(exactly = 1) { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), mayaMemoNote) }
            coVerify(exactly = 0) { zashiProposalRepository.createExactInputSwapProposal(any(), any()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /**
     * Maya's memo note quote is the only one: a Ledger account cannot build it, so the swap fails with the Ledger's
     * own reason rather than any zero-amount copy.
     */
    @Test
    fun aLedgerAccountWithOnlyAMemoNoteQuoteShowsTheLedgerReason() =
        runBlocking {
            account = mockk<LedgerAccount> { every { isSpendable } returns true }
            near.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("near"))
            val mayaMemoNote = memoNoteQuote()
            maya.quoteFlow.value = SwapQuoteData.Success(mayaMemoNote)

            assertEquals(SwapProposalOutcome.Failed, useCase.build(mayaMemoNote))

            verify(exactly = 1) {
                navigateToError(
                    match { (it as? ErrorArgs.General)?.exception is LedgerMemoNoteDepositException },
                    any()
                )
            }
        }

    /**
     * NEAR's deposit cannot be built either: its own failure says more than the Ledger's refusal of Maya's memo
     * note, so that is the one shown.
     */
    @Test
    fun anotherQuotesFailureWinsOverTheLedgerMemoNoteRefusal() =
        runBlocking {
            account = mockk<LedgerAccount> { every { isSpendable } returns true }
            val nearFailure = IllegalStateException("near")
            val tiedNear = quote(SwapProvider.NEAR, amountOut = "10")
            givenQuotes(near = tiedNear, maya = memoNoteQuote(amountOut = "10"))
            coEvery { ledgerProposalPipeline.createExactInputSwapProposal(any(), tiedNear) } throws nearFailure

            assertEquals(SwapProposalOutcome.Failed, useCase.build(shownQuote()))

            verify(exactly = 1) { navigateToError(ErrorArgs.General(nearFailure), any()) }
        }

    /**
     * The data source's own Ledger refusal arrives wrapped as the cause of a [TransactionProposalNotCreatedException]:
     * it still ranks behind NEAR's failure, though Maya's quote is tried last.
     */
    @Test
    fun anotherQuotesFailureWinsOverTheWrappedLedgerMemoNoteRefusal() =
        runBlocking {
            val nearFailure = IllegalStateException("near")
            val mayaMemoNote = memoNoteQuote(amountOut = "5")
            givenQuotes(near = quote(SwapProvider.NEAR, amountOut = "10"), maya = mayaMemoNote)
            givenBuildFails(SwapProvider.NEAR, nearFailure)
            coEvery { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), mayaMemoNote) } throws
                TransactionProposalNotCreatedException(LedgerMemoNoteDepositException())

            assertEquals(SwapProposalOutcome.Failed, useCase.build(shownQuote()))

            coVerify(exactly = 1) { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), mayaMemoNote) }
            verify(exactly = 1) { navigateToError(ErrorArgs.General(nearFailure), any()) }
        }

    /**
     * No quote could be built, but a new round started after the build let go of its lock and before its failure
     * was shown: the failure belongs to no round on screen, so nothing is navigated.
     */
    @Test
    fun aFailureIsNotShownOnceANewRoundStartedAfterTheBuild() =
        runBlocking {
            givenQuotes()
            givenBuildFails(SwapProvider.MAYA, InsufficientFundsException())
            givenBuildFails(SwapProvider.NEAR, InsufficientFundsException())
            val newRoundAfterBuild = NewRoundOnSecondReadAfterClear(aggregator)

            assertEquals(SwapProposalOutcome.Dropped, useCase(newRoundAfterBuild).build(mayaQuote))

            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /**
     * NEAR offered the only quote and SwapKit answered with an error. NEAR's deposit cannot be built: NEAR's quote
     * is not dropped, so up to the moment the failure clears the quote the screen still shows NEAR's quote, never
     * SwapKit's error, and the failure then shows.
     */
    @Test
    fun theOnlyQuoteFailingNeverExposesAnotherProvidersError() =
        runBlocking {
            near.quoteFlow.value = SwapQuoteData.Success(nearQuote)
            maya.quoteFlow.value = SwapQuoteData.Error(SwapMode.EXACT_INPUT, IllegalStateException("maya"))
            givenBuildFails(SwapProvider.NEAR, InsufficientFundsException())
            val shownBeforeClear = QuoteShownBeforeClear(aggregator)

            assertEquals(SwapProposalOutcome.Failed, useCase(shownBeforeClear).build(nearQuote))

            assertEquals(SwapQuoteData.Success(nearQuote), shownBeforeClear.shown)
            assertNull(aggregator.quote.first())
            verify(exactly = 1) { navigationRouter.forward(InsufficientFundsArgs) }
        }

    /** With no priority failure, the failure of the last quote tried shows, once. */
    @Test
    fun anyOtherFailureShowsTheLastOneOnceNoQuoteCanBeBuilt() =
        runBlocking {
            givenQuotes()
            val nearFailure = IllegalStateException("near")
            givenBuildFails(SwapProvider.MAYA, IllegalStateException("maya"))
            givenBuildFails(SwapProvider.NEAR, nearFailure)

            assertEquals(SwapProposalOutcome.Failed, useCase.build(mayaQuote, isQuoteScreenOpen = true))

            val navigate = slot<NavigationRouter.(Any) -> Unit>()
            verify(exactly = 1) { navigateToError(ErrorArgs.General(nearFailure), capture(navigate)) }
            navigate.captured(navigationRouter, ErrorDialog)
            verify(exactly = 1) { navigationRouter.replaceFrom(SwapQuoteArgs::class, ErrorDialog) }
        }

    /**
     * A new quote round starts while the deposit of the previous one is still being built, and that build then fails:
     * no fallback is built, no failure shows and the new round's quote is left alone.
     */
    @Test
    fun aFailedBuildWhoseRoundEndedIsDroppedWithItsFallback() =
        runBlocking {
            givenQuotes()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), match { it.isMaya }) } coAnswers {
                started.complete(Unit)
                release.await()
                throw InsufficientFundsException()
            }

            val build = async { useCase.build(mayaQuote) }
            started.await()
            startNewRound()
            near.quoteFlow.value = SwapQuoteData.Success(nearQuote)
            release.complete(Unit)

            assertEquals(SwapProposalOutcome.Dropped, build.await())
            coVerify(exactly = 0) { zashiProposalRepository.createExactInputSwapProposal(any(), match { !it.isMaya }) }
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
            assertShown(nearQuote)
        }

    /**
     * The earlier round's build finishes after the round ended: its proposal is cleared, and the new round's build,
     * which waited for it, keeps its own.
     */
    @Test
    fun aBuildWhoseRoundEndedLeavesTheNewRoundsProposalAlone() =
        runBlocking {
            givenQuotes()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), match { it.isMaya }) } coAnswers {
                started.complete(Unit)
                release.await()
                proposalOf(secondArg()).also { zashiProposal.value = it }
            }

            val stale = async { useCase.build(mayaQuote) }
            started.await()
            startNewRound()
            near.quoteFlow.value = SwapQuoteData.Success(nearQuote)
            val current = async { useCase.build(nearQuote) }
            release.complete(Unit)

            assertEquals(SwapProposalOutcome.Dropped, stale.await())
            assertEquals(SwapProposalOutcome.Built, current.await())
            assertTrue(useCase.isBuilt(nearQuote))
        }

    /**
     * Leaving the swap form clears the swap and so ends the round while its deposit is still being built: the build
     * is dropped, its proposal cleared, and nothing navigates.
     */
    @Test
    fun leavingTheFormDropsTheDepositBeingBuilt() =
        runBlocking {
            givenQuotes()
            val (started, release) = givenSlowBuild(SwapProvider.MAYA) { quote -> proposalOf(quote) }

            val build = async { useCase.build(mayaQuote) }
            started.await()
            aggregator.clear()
            release.complete(Unit)

            assertEquals(SwapProposalOutcome.Dropped, build.await())
            assertNull(zashiProposal.value)
            assertFalse(useCase.isBuilt(mayaQuote))
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /**
     * Closing the quote sheet clears the quote and so ends the round of a provider switch still building its deposit:
     * the switch's build is dropped and its proposal cleared, so Confirm can never pay it.
     */
    @Test
    fun closingTheQuoteSheetDropsAProviderSwitchBuild() =
        runBlocking {
            givenQuotes(
                near = quote(SwapProvider.NEAR, amountOut = "10"),
                maya = quote(SwapProvider.MAYA, amountOut = "5")
            )
            aggregator.selectProvider(SwapProvider.MAYA)
            val switched = shownQuote()
            val (started, release) = givenSlowBuild(SwapProvider.MAYA) { quote -> proposalOf(quote) }

            val build = async { useCase.build(switched, isQuoteScreenOpen = true) }
            started.await()
            aggregator.clearQuote()
            release.complete(Unit)

            assertEquals(SwapProposalOutcome.Dropped, build.await())
            assertNull(zashiProposal.value)
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /**
     * Closing the quote sheet while a provider switch's build fails drops that failure together with its fallback:
     * NEAR's deposit is never built for a round that has ended, and nothing is shown.
     */
    @Test
    fun closingTheQuoteSheetDropsTheFallbackOfAFailedSwitchBuild() =
        runBlocking {
            givenQuotes(
                near = quote(SwapProvider.NEAR, amountOut = "10"),
                maya = quote(SwapProvider.MAYA, amountOut = "5")
            )
            aggregator.selectProvider(SwapProvider.MAYA)
            val switched = shownQuote()
            val (started, release) = givenSlowBuild(SwapProvider.MAYA) { throw InsufficientFundsException() }

            val build = async { useCase.build(switched, isQuoteScreenOpen = true) }
            started.await()
            aggregator.clearQuote()
            release.complete(Unit)

            assertEquals(SwapProposalOutcome.Dropped, build.await())
            coVerify(exactly = 0) {
                zashiProposalRepository.createExactInputSwapProposal(any(), match { it.provider == SwapProvider.NEAR })
            }
            assertNull(zashiProposal.value)
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
            verify(exactly = 0) { navigateToError(any(), any()) }
        }

    /**
     * Makes [provider]'s deposit build wait until the returned release completes, then run [result]; the first
     * deferred completes once the build has started.
     */
    private fun givenSlowBuild(
        provider: SwapProvider,
        result: suspend (SwapQuote) -> ExactInputSwapTransactionProposal,
    ): Pair<CompletableDeferred<Unit>, CompletableDeferred<Unit>> {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery {
            zashiProposalRepository.createExactInputSwapProposal(any(), match { it.provider == provider })
        } coAnswers {
            started.complete(Unit)
            release.await()
            result(secondArg()).also { zashiProposal.value = it }
        }
        return started to release
    }

    private fun givenQuotes(near: SwapQuote = nearQuote, maya: SwapQuote = mayaQuote) {
        this.near.quoteFlow.value = SwapQuoteData.Success(near)
        this.maya.quoteFlow.value = SwapQuoteData.Success(maya)
    }

    /** Starts a new quote round, as a new request of the user does, asking NEAR alone. */
    private fun startNewRound() =
        aggregator.requestExactOutputQuote(
            amount = BigDecimal.ONE,
            address = "destination",
            refundAddress = { "refund" },
            destinationAsset = SwapAssetTestFixture.asset(),
            slippage = BigDecimal.ONE
        )

    private fun givenBuildFails(provider: SwapProvider, failure: Exception) {
        coEvery {
            zashiProposalRepository.createExactInputSwapProposal(any(), match { it.provider == provider })
        } throws failure
    }

    private suspend fun shownQuote(): SwapQuote = assertIs<SwapQuoteData.Success>(aggregator.quote.first()).quote

    private suspend fun assertShown(quote: SwapQuote) = assertEquals(quote, shownQuote())

    private suspend fun successQuotes(): List<SwapQuote> =
        aggregator.quotes
            .first()
            .orEmpty()
            .filterIsInstance<SwapQuoteData.Success>()
            .map { it.quote }

    private val SwapQuote.isMaya: Boolean
        get() = provider == SwapProvider.MAYA

    private fun tooLarge() =
        TransactionProposalNotCreatedException(
            TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
        )

    private suspend fun proposalOf(quote: SwapQuote) =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Unified.new(quote.depositAddress.address),
            amount = Zatoshi(quote.amountIn.toLong()),
            memo = Memo(""),
            proposal = mockk<Proposal>(relaxed = true),
            quote = quote,
        )

    private fun memoNoteQuote(amountOut: String = "10") =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal(MEMO_NOTE_AMOUNT),
            amountInFormatted = BigDecimal("0.002"),
            amountOutFormatted = BigDecimal(amountOut),
            depositAddress = VAULT,
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = SwapProvider.MAYA,
            depositMemo = MEMO,
            depositMemoAddress = MAYA_UA
        )

    private fun quote(provider: SwapProvider, amountOut: String) =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal("100"),
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal(amountOut),
            depositAddress = "deposit-${provider.value}",
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = provider
        )
}

private const val MEMO_NOTE_AMOUNT = 200_000L
private const val VAULT = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"
private const val MAYA_UA =
    "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vn" +
        "r90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582"
private const val MEMO = "=:ETH.USDC:0xdestination/u1refund:213858300/3/0:_/nc:15/0"

/**
 * [delegate], except that a new quote round starts at the second read of [round] after [clearQuote]: the first read
 * is the build taking the round its own clearing started, the second the check right before its failure is shown.
 */
private class NewRoundOnSecondReadAfterClear(
    private val delegate: SwapAggregatorRepositoryImpl
) : SwapAggregatorRepository by delegate {
    private var readsUntilNewRound = -1

    override val round: Long
        get() {
            if (readsUntilNewRound == 0) delegate.clearQuote()
            if (readsUntilNewRound >= 0) readsUntilNewRound--
            return delegate.round
        }

    override fun clearQuote() {
        delegate.clearQuote()
        readsUntilNewRound = 1
    }
}

/** [delegate], recording the quote selected right before [clearQuote] clears it. */
private class QuoteShownBeforeClear(
    private val delegate: SwapAggregatorRepositoryImpl
) : SwapAggregatorRepository by delegate {
    var shown: SwapQuoteData? = null
        private set

    override fun clearQuote() {
        shown = runBlocking { delegate.quote.first() }
        delegate.clearQuote()
    }
}
