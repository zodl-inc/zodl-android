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
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.datasource.pays
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.FakeSwapRepository
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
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
    private val accountDataSource =
        mockk<AccountDataSource> {
            coEvery { getSelectedAccount() } returns mockk<ZodlAccount> { every { isSpendable } returns true }
        }
    private val walletSynchronizer =
        mockk<Synchronizer> { coEvery { validateAddress(any()) } returns AddressType.Unified }

    private val useCase =
        CreateSwapProposalUseCase(
            navigationRouter = navigationRouter,
            navigateToErrorUseCase = navigateToError,
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = mockk<KeystoneProposalRepository>(relaxed = true),
            ledgerProposalPipeline = mockk<LedgerProposalPipeline>(relaxed = true),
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

            val outcome = useCase.build(mayaQuote, aggregator)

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

            val outcome = useCase.build(shownQuote(), aggregator, isQuoteScreenOpen = true)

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

            val outcome = useCase.build(mayaQuote, aggregator)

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

            val outcome = useCase.build(mayaQuote, aggregator)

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

            val failed = async { useCase.build(mayaQuote, aggregator) }
            sheetShown.await()
            givenQuotes()
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } coAnswers {
                proposalOf(secondArg()).also { zashiProposal.value = it }
            }

            assertEquals(SwapProposalOutcome.Built, useCase.build(nearQuote, aggregator))
            answer.complete(TooManyNotesOutcome.OK)
            assertEquals(SwapProposalOutcome.TooManyNotes(TooManyNotesOutcome.OK), failed.await())
        }

    /** With no priority failure, the failure of the last quote tried shows, once. */
    @Test
    fun anyOtherFailureShowsTheLastOneOnceNoQuoteCanBeBuilt() =
        runBlocking {
            givenQuotes()
            val nearFailure = IllegalStateException("near")
            givenBuildFails(SwapProvider.MAYA, IllegalStateException("maya"))
            givenBuildFails(SwapProvider.NEAR, nearFailure)

            assertEquals(SwapProposalOutcome.Failed, useCase.build(mayaQuote, aggregator, isQuoteScreenOpen = true))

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

            val build = async { useCase.build(mayaQuote, aggregator) }
            started.await()
            aggregator.clearQuote()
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

            val stale = async { useCase.build(mayaQuote, aggregator) }
            started.await()
            aggregator.clearQuote()
            near.quoteFlow.value = SwapQuoteData.Success(nearQuote)
            val current = async { useCase.build(nearQuote, aggregator) }
            release.complete(Unit)

            assertEquals(SwapProposalOutcome.Dropped, stale.await())
            assertEquals(SwapProposalOutcome.Built, current.await())
            assertTrue(useCase.isBuilt(nearQuote))
        }

    private fun givenQuotes(near: SwapQuote = nearQuote, maya: SwapQuote = mayaQuote) {
        this.near.quoteFlow.value = SwapQuoteData.Success(near)
        this.maya.quoteFlow.value = SwapQuoteData.Success(maya)
    }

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
