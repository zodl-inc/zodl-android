package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.SwapDepositPayment
import co.electriccoin.zcash.ui.common.datasource.SwapMemoNoteDepositRequest
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.FakeSwapQuote
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.LedgerMemoNoteDepositException
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusal
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusedException
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.zecdev.zip321.parser.ParserContext
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A deposit proposal counts as built only once it pays the quote and, for Keystone and Ledger, carries its PCZT;
 * a build cancelled midway leaves nothing behind that the quote screen could confirm.
 */
class CreateSwapProposalUseCaseTest {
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
            provider = SwapProvider.MAYA
        )

    private val memoNoteQuote =
        FakeSwapQuote(
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = SwapAssetTestFixture.asset(),
            mode = SwapMode.EXACT_INPUT,
            amountIn = BigDecimal(MEMO_NOTE_AMOUNT),
            amountInFormatted = BigDecimal("0.002"),
            amountOutFormatted = BigDecimal.ONE,
            depositAddress = VAULT,
            destinationAddress = "destination",
            refundAddress = "refund",
            provider = SwapProvider.MAYA,
            depositMemo = MEMO,
            depositMemoAddress = MAYA_UA
        )

    private val zashiProposal = MutableStateFlow<TransactionProposal?>(null)
    private val keystoneProposal = MutableStateFlow<TransactionProposal?>(null)
    private val ledgerProposal = MutableStateFlow<TransactionProposal?>(null)
    private var keystonePczt: Pczt? = null
    private var ledgerPczt: Pczt? = null

    private val zashiProposalRepository =
        mockk<ZashiProposalRepository>(relaxed = true) {
            every { transactionProposal } returns zashiProposal
            every { clear() } answers { zashiProposal.value = null }
        }
    private val keystoneProposalRepository =
        mockk<KeystoneProposalRepository>(relaxed = true) {
            every { transactionProposal } returns keystoneProposal
            every { getProposalPCZT() } answers { keystonePczt }
            every { clear() } answers {
                keystoneProposal.value = null
                keystonePczt = null
            }
        }
    private val ledgerProposalPipeline =
        mockk<LedgerProposalPipeline>(relaxed = true) {
            every { transactionProposal } returns ledgerProposal
            every { getProposalPCZT() } answers { ledgerPczt }
            every { clear() } answers {
                ledgerProposal.value = null
                ledgerPczt = null
            }
        }
    private val swapRepository = mockk<SwapAggregatorRepository>(relaxed = true)
    private val accountDataSource = mockk<AccountDataSource>()
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val navigateToErrorUseCase = mockk<NavigateToErrorUseCase>(relaxed = true)
    private val navigateToTooManyNotes =
        mockk<NavigateToTooManyNotesUseCase> {
            coEvery { this@mockk() } returns TooManyNotesOutcome.OK
            coEvery { replacingQuote(any()) } returns TooManyNotesOutcome.DISMISSED
            every { requestOnSwapForm() } returns Unit
        }

    @Test
    fun aZodlProposalPayingTheQuoteIsBuilt() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            zashiProposal.value = proposal(quote)

            assertTrue(useCase.isBuilt(quote))
        }

    @Test
    fun aProposalOfAnotherQuoteIsNotBuilt() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            zashiProposal.value = proposal(quote, depositAddress = "other-deposit")

            assertFalse(useCase.isBuilt(quote))
        }

    @Test
    fun aKeystoneProposalIsBuiltOnlyWithItsPczt() =
        runBlocking {
            val useCase = useCase(spendable<KeystoneAccount>())
            keystoneProposal.value = proposal(quote)

            assertFalse(useCase.isBuilt(quote))

            keystonePczt = mockk(relaxed = true)
            assertTrue(useCase.isBuilt(quote))
        }

    @Test
    fun aLedgerProposalIsBuiltOnlyWithItsPczt() =
        runBlocking {
            val useCase = useCase(spendable<LedgerAccount>())
            ledgerProposal.value = proposal(quote)

            assertFalse(useCase.isBuilt(quote))

            ledgerPczt = mockk(relaxed = true)
            assertTrue(useCase.isBuilt(quote))
        }

    /**
     * Cancelled while the PCZT is being created (another provider was tapped), the build clears the proposal it
     * had already set, so no proposal without a PCZT is left for the quote screen to accept.
     */
    @Test
    fun aBuildCancelledMidwayLeavesNoPartialProposal() =
        runBlocking {
            val useCase = useCase(spendable<KeystoneAccount>())
            val pcztStarted = CompletableDeferred<Unit>()
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) } coAnswers {
                proposal(quote).also { keystoneProposal.value = it }
            }
            coEvery { keystoneProposalRepository.createPCZTFromProposal() } coAnswers {
                pcztStarted.complete(Unit)
                awaitCancellation()
            }

            val build = launch { useCase.builds(quote) }
            pcztStarted.await()
            build.cancelAndJoin()

            assertNull(keystoneProposal.value)
            assertFalse(useCase.isBuilt(quote))
            coVerify(exactly = 0) { swapRepository.clearQuote() }
        }

    /**
     * A build failing under the open quote screen, as after picking another provider, drops the quote and replaces
     * the quote screen by the failure in one command, so no quote screen without a quote is left waiting behind the
     * failure and no second command can be dropped between closing it and showing the failure.
     */
    @Test
    fun aFailureUnderTheOpenQuoteScreenReplacesItByTheFailure() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                InsufficientFundsException()

            assertFalse(useCase.builds(quote, isQuoteScreenOpen = true))

            coVerifyOrder {
                swapRepository.clearQuote()
                navigationRouter.replaceFrom(SwapQuoteArgs::class, InsufficientFundsArgs)
            }
            verify(exactly = 0) { navigationRouter.backTo(any()) }
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
        }

    /**
     * The quote screen of a swap paying an exact output was opened from the pay form, and the error replaces it in one
     * command, so it closes back to that form.
     */
    @Test
    fun aFailedExactOutputBuildUnderTheOpenQuoteScreenReplacesItByTheError() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            val exactOutput =
                FakeSwapQuote(
                    originAsset = SwapAssetTestFixture.zecAsset(),
                    destinationAsset = SwapAssetTestFixture.asset(),
                    mode = SwapMode.EXACT_OUTPUT,
                    amountIn = BigDecimal("100"),
                    amountInFormatted = BigDecimal.ONE,
                    amountOutFormatted = BigDecimal.ONE,
                    depositAddress = "deposit",
                    destinationAddress = "destination",
                    refundAddress = "refund",
                    provider = SwapProvider.MAYA
                )
            coEvery { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) } throws
                IllegalStateException("build failed")

            assertFalse(useCase.builds(exactOutput, isQuoteScreenOpen = true))

            val navigate = slot<NavigationRouter.(Any) -> Unit>()
            verify(exactly = 1) { navigateToErrorUseCase(any(), capture(navigate)) }
            navigate.captured(navigationRouter, ErrorDialog)
            verify(exactly = 1) { navigationRouter.replaceFrom(SwapQuoteArgs::class, ErrorDialog) }
            verify(exactly = 0) { navigationRouter.backTo(any()) }
            verify(exactly = 0) { navigationRouter.forward(*anyVararg()) }
        }

    /**
     * Before the quote screen opens, a failed build only routes to the failure: there is no quote screen to close
     * and the swap form stays where it is.
     */
    @Test
    fun aFailureBeforeTheQuoteScreenOpensNavigatesNowhereBack() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                InsufficientFundsException()

            assertFalse(useCase.builds(quote))

            coVerify(exactly = 1) { swapRepository.clearQuote() }
            verify(exactly = 0) { navigationRouter.backTo(any()) }
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
            verify(exactly = 1) { navigationRouter.forward(InsufficientFundsArgs) }
        }

    @Test
    fun aSuccessfulBuildUnderTheOpenQuoteScreenKeepsIt() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            coEvery { zashiProposalRepository.createExactInputSwapProposal(any(), any()) } coAnswers {
                proposal(quote).also { zashiProposal.value = it }
            }

            assertTrue(useCase.builds(quote, isQuoteScreenOpen = true))

            assertTrue(useCase.isBuilt(quote))
            coVerify(exactly = 0) { swapRepository.clearQuote() }
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
        }

    /**
     * A quote with a memo note address is proposed from the two-payment ZIP-321 request, its value to the vault and
     * a zero-valued note carrying its memo to its unified address, through the selected account's pipeline; never
     * as a single send.
     */
    @Test
    fun aMemoNoteQuoteOfAZodlAccountIsProposedFromTheTwoPaymentRequest() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())

            assertTrue(useCase.builds(memoNoteQuote))

            coVerify(exactly = 1) {
                zashiProposalRepository.createExactInputMemoNoteSwapProposal(
                    match { it.isMemoNoteRequestOf(memoNoteQuote) },
                    memoNoteQuote
                )
            }
            coVerify(exactly = 0) { zashiProposalRepository.createExactInputSwapProposal(any(), any()) }
        }

    @Test
    fun aMemoNoteQuoteOfAKeystoneAccountIsProposedFromTheTwoPaymentRequestWithItsPczt() =
        runBlocking {
            val useCase = useCase(spendable<KeystoneAccount>())

            assertTrue(useCase.builds(memoNoteQuote))

            coVerifyOrder {
                keystoneProposalRepository.createExactInputMemoNoteSwapProposal(
                    match { it.isMemoNoteRequestOf(memoNoteQuote) },
                    memoNoteQuote
                )
                keystoneProposalRepository.createPCZTFromProposal()
            }
            coVerify(exactly = 0) { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) }
        }

    /**
     * A Ledger never shows the zero-valued memo note, which carries where the swap pays out, so a Ledger account
     * never has a memo note deposit proposed: the quote fails with [LedgerMemoNoteDepositException] before its
     * pipeline is asked for anything.
     */
    @Test
    fun aMemoNoteQuoteOfALedgerAccountIsNeverProposed() =
        runBlocking {
            val useCase = useCase(spendable<LedgerAccount>())

            assertFalse(useCase.builds(memoNoteQuote))

            coVerify(exactly = 0) { ledgerProposalPipeline.createExactInputSwapProposal(any(), any()) }
            coVerify(exactly = 0) { ledgerProposalPipeline.createPCZTFromProposal() }
            verify(exactly = 1) {
                navigateToErrorUseCase(
                    match { (it as? ErrorArgs.General)?.exception is LedgerMemoNoteDepositException },
                    any()
                )
            }
        }

    /** A quote without a memo note address, such as NEAR's, keeps its single send carrying its memo. */
    @Test
    fun aQuoteWithoutAMemoNoteAddressKeepsItsSingleSend() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            val nearQuote =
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
                    provider = SwapProvider.NEAR,
                    depositMemo = "near-memo"
                )

            assertTrue(useCase.builds(nearQuote))

            coVerify(exactly = 1) {
                zashiProposalRepository.createExactInputSwapProposal(
                    match {
                        it.destination.address == "deposit" &&
                            it.amount == Zatoshi(100) &&
                            it.memo.value == "near-memo"
                    },
                    nearQuote
                )
            }
            coVerify(exactly = 0) { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), any()) }
        }

    /** A memo note deposit pays an exact input only; any other mode fails without proposing anything. */
    @Test
    fun aMemoNoteQuoteWithAnExactOutputIsNeverProposed() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            val exactOutput =
                FakeSwapQuote(
                    originAsset = SwapAssetTestFixture.zecAsset(),
                    destinationAsset = SwapAssetTestFixture.asset(),
                    mode = SwapMode.EXACT_OUTPUT,
                    amountIn = BigDecimal(MEMO_NOTE_AMOUNT),
                    amountInFormatted = BigDecimal("0.002"),
                    amountOutFormatted = BigDecimal.ONE,
                    depositAddress = VAULT,
                    destinationAddress = "destination",
                    refundAddress = "refund",
                    provider = SwapProvider.MAYA,
                    depositMemo = MEMO,
                    depositMemoAddress = MAYA_UA
                )

            assertFalse(useCase.builds(exactOutput))

            coVerify(exactly = 0) { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), any()) }
            coVerify(exactly = 0) { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) }
            verify(exactly = 1) { navigateToErrorUseCase(any(), any()) }
        }

    /**
     * A Maya deposit needing more notes than fit in one transaction within the account's size bound ends on the
     * too-many-notes sheet, as NEAR's does, and its outcome reaches the caller; no error screen is shown.
     */
    @Test
    fun aMemoNoteDepositOverTheSizeBoundShowsTheTooManyNotesSheet() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            coEvery { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), any()) } throws
                TransactionProposalNotCreatedException(
                    TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
                )

            val outcome = useCase.build(memoNoteQuote)

            assertEquals(SwapProposalOutcome.TooManyNotes(TooManyNotesOutcome.OK), outcome)
            coVerify(exactly = 1) { navigateToTooManyNotes() }
            coVerify(exactly = 1) { swapRepository.clearQuote() }
            verify(exactly = 0) { navigateToErrorUseCase(any(), any()) }
            assertFalse(useCase.isBuilt(memoNoteQuote))
        }

    /**
     * Under the open quote screen, after a provider switch, the sheet is handed to the swap form, which replaces the
     * quote screen by it, instead of being awaited by the closing screen; the build itself navigates nowhere, so no
     * command of its own can race the form's.
     */
    @Test
    fun aDepositOverTheSizeBoundAfterAProviderSwitchIsHandedToTheSwapForm() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            coEvery { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), any()) } throws
                TransactionProposalNotCreatedException(
                    TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
                )

            val outcome = useCase.build(memoNoteQuote, isQuoteScreenOpen = true)

            assertEquals(SwapProposalOutcome.Failed, outcome)
            verify(exactly = 1) { navigateToTooManyNotes.requestOnSwapForm() }
            coVerify(exactly = 0) { navigateToTooManyNotes() }
            coVerify(exactly = 0) { navigateToTooManyNotes.replacingQuote(any()) }
            verify(exactly = 0) { navigationRouter.backTo(any()) }
            verify(exactly = 0) { navigationRouter.replaceFrom(any(), *anyVararg()) }
            verify(exactly = 0) { navigateToErrorUseCase(any(), any()) }
        }

    /** Under the open quote screen of a payment, which has no swap form underneath, the sheet replaces it directly. */
    @Test
    fun anExactOutputDepositOverTheSizeBoundAfterAProviderSwitchReplacesTheQuoteScreen() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            val exactOutput =
                FakeSwapQuote(
                    originAsset = SwapAssetTestFixture.zecAsset(),
                    destinationAsset = SwapAssetTestFixture.asset(),
                    mode = SwapMode.EXACT_OUTPUT,
                    amountIn = BigDecimal("100"),
                    amountInFormatted = BigDecimal.ONE,
                    amountOutFormatted = BigDecimal.ONE,
                    depositAddress = "deposit",
                    destinationAddress = "destination",
                    refundAddress = "refund",
                    provider = SwapProvider.NEAR
                )
            coEvery { zashiProposalRepository.createExactOutputSwapProposal(any(), any()) } throws
                TransactionProposalNotCreatedException(
                    TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
                )

            val outcome = useCase.build(exactOutput, isQuoteScreenOpen = true)

            assertEquals(SwapProposalOutcome.TooManyNotes(TooManyNotesOutcome.DISMISSED), outcome)
            coVerify(exactly = 1) { navigateToTooManyNotes.replacingQuote(any()) }
            verify(exactly = 0) { navigateToTooManyNotes.requestOnSwapForm() }
            verify(exactly = 0) { navigationRouter.backTo(any()) }
        }

    /** NEAR's single-send deposit over the size bound ends on the same sheet. */
    @Test
    fun aSendDepositOverTheSizeBoundShowsTheTooManyNotesSheet() =
        runBlocking {
            val useCase = useCase(spendable<KeystoneAccount>())
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) } throws
                TransactionProposalNotCreatedException(
                    TransactionEncoderException.ProposalTooLargeException(RuntimeException("raw"))
                )

            assertFalse(useCase.builds(quote))

            coVerify(exactly = 1) { navigateToTooManyNotes() }
            verify(exactly = 0) { navigateToErrorUseCase(any(), any()) }
        }

    /** An account that cannot spend is refused before anything is derived from the quote. */
    @Test
    fun anAccountThatCannotSpendIsRefusedBeforeAnyProposal() =
        runBlocking {
            val useCase = useCase(mockk<ZodlAccount> { every { isSpendable } returns false })

            assertFalse(useCase.builds(memoNoteQuote))

            coVerify(exactly = 0) { zashiProposalRepository.createExactInputMemoNoteSwapProposal(any(), any()) }
            verify(exactly = 1) { navigateToErrorUseCase(any(), any()) }
        }

    @Test
    fun aMemoNoteProposalPayingTheQuoteIsBuilt() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>())
            zashiProposal.value =
                ExactInputSwapTransactionProposal(
                    destination = WalletAddress.Transparent.new(VAULT),
                    amount = Zatoshi(MEMO_NOTE_AMOUNT),
                    memo = Memo(""),
                    proposal = mockk<Proposal>(relaxed = true),
                    quote = memoNoteQuote,
                    memoNote = SwapDepositPayment(address = MAYA_UA, amount = Zatoshi(0L), memo = MEMO),
                )

            assertTrue(useCase.isBuilt(memoNoteQuote))
        }

    /**
     * A PQ-only deposit address reaches the proposal pipelines typed as [WalletAddress.TPQ], so the data
     * source refuses it on mainnet and for a hardware wallet, and the review shows it as transparent-like.
     */
    @Test
    fun aTPQOnlyDepositAddressIsProposedAsATPQDestination() =
        runBlocking {
            val useCase = useCase(spendable<ZodlAccount>(), isTPQOnlyDeposit = true)

            useCase.build(quote)

            coVerify {
                zashiProposalRepository.createExactInputSwapProposal(
                    match { it.destination is WalletAddress.TPQ && it.destination.address == "deposit" },
                    quote
                )
            }
        }

    @Test
    fun aTPQOnlyDepositRefusedByTheDataSourceShowsTheFailureAndBuildsNothing() =
        runBlocking {
            val refusal =
                TransactionProposalNotCreatedException(TPQRecipientRefusedException(TPQRecipientRefusal.LEDGER))
            val useCase = useCase(spendable<KeystoneAccount>(), isTPQOnlyDeposit = true)
            coEvery { keystoneProposalRepository.createExactInputSwapProposal(any(), any()) } throws refusal

            assertFalse(useCase.builds(quote))
            coVerify(exactly = 0) { keystoneProposalRepository.createPCZTFromProposal() }
            verify(exactly = 1) {
                navigateToErrorUseCase(
                    match {
                        (it as? ErrorArgs.General)?.exception?.cause is TPQRecipientRefusedException
                    },
                    any()
                )
            }
        }

    private fun String.isMemoNoteRequestOf(quote: FakeSwapQuote): Boolean =
        SwapMemoNoteDepositRequest.payments(this, ParserContext.MAINNET) ==
            listOf(
                SwapDepositPayment(
                    address = quote.depositAddress.address,
                    amount = Zatoshi(quote.amountIn.toLong()),
                    memo = null
                ),
                SwapDepositPayment(address = MAYA_UA, amount = Zatoshi(0L), memo = quote.depositMemo),
            )

    private suspend fun useCase(
        account: WalletAccount,
        isTPQOnlyDeposit: Boolean = false
    ): CreateSwapProposalUseCase {
        coEvery { accountDataSource.getSelectedAccount() } returns account
        val synchronizer =
            mockk<Synchronizer> {
                coEvery { validateAddress(any()) } returns AddressType.Unified
                coEvery { isTPQAddress(any()) } returns isTPQOnlyDeposit
            }
        return createSwapProposalUseCase(
            swapRepository = swapRepository,
            navigationRouter = navigationRouter,
            navigateToErrorUseCase = navigateToErrorUseCase,
            zashiProposalRepository = zashiProposalRepository,
            keystoneProposalRepository = keystoneProposalRepository,
            ledgerProposalPipeline = ledgerProposalPipeline,
            accountDataSource = accountDataSource,
            synchronizerProvider =
                mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns synchronizer },
            navigateToTooManyNotes = navigateToTooManyNotes
        )
    }

    private suspend fun CreateSwapProposalUseCase.builds(quote: FakeSwapQuote, isQuoteScreenOpen: Boolean = false) =
        build(quote, isQuoteScreenOpen) == SwapProposalOutcome.Built

    private inline fun <reified T : WalletAccount> spendable(): T = mockk<T> { every { isSpendable } returns true }

    private suspend fun proposal(quote: FakeSwapQuote, depositAddress: String = "deposit") =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Unified.new(depositAddress),
            amount = Zatoshi(100),
            memo = Memo(""),
            proposal = mockk<Proposal>(relaxed = true),
            quote = quote,
        )
}

private const val MEMO_NOTE_AMOUNT = 200_000L

private const val VAULT = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"

private const val MAYA_UA =
    "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vn" +
        "r90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582"

private const val MEMO = "=:ETH.USDC:0xdestination/u1refund:213858300/3/0:_/nc:15/0"
