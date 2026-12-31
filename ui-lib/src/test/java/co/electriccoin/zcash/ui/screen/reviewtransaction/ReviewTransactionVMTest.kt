package co.electriccoin.zcash.ui.screen.reviewtransaction

import androidx.compose.ui.graphics.Color
import androidx.navigation.NavBackStackEntry
import androidx.navigation.serialization.generateHashCode
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.RegularTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SendTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TPQMigrationTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.metadata.MetadataV3
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.usecase.AccountIconFixtures
import co.electriccoin.zcash.ui.common.usecase.CancelProposalFlowUseCase
import co.electriccoin.zcash.ui.common.usecase.EditAccountFixtures
import co.electriccoin.zcash.ui.common.usecase.ObserveContactByAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.asPrivacySensitive
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The sending account's row shows the account's icon as the rest of the app does: the Zodl mark on
 * the account's colour once it has one, its own drawable before.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReviewTransactionVMTest {
    private val zodl = EditAccountFixtures.zodl()

    private val accounts = MutableStateFlow<List<WalletAccount>?>(listOf(zodl, EditAccountFixtures.viewOnly()))

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aColoredZodlAccountSendsWithItsMarkOnItsColor() =
        runTest {
            val vm = vm(metadata = mapOf(zodl.sdkAccount.accountUuid to AccountIconFixtures.metadata(Color(COLOR))))
            collect(vm)

            assertEquals(
                ImageResource.Layered(
                    background = Color(COLOR),
                    foreground = ImageResource.ByDrawable(R.drawable.ic_item_zodl_glyph)
                ),
                sender(vm).icon
            )
        }

    @Test
    fun aZodlAccountWithoutAColorSendsWithItsOwnIcon() =
        runTest {
            val vm = vm(metadata = emptyMap())
            collect(vm)

            assertEquals(imageRes(zodl.icon), sender(vm).icon)
        }

    /** The PQ migration renders with its own header, plain summary rows and a pinned acknowledgement. */
    @Test
    fun theQuantumSafeMigrationHasItsOwnHeaderRowsAndPinnedAcknowledgement() =
        runTest {
            val entry = mockk<TPQMigrationEntry>(relaxed = true)
            val vm = tpqVm(tpqMigrationProposal(), entry)
            collect(vm)

            val state = assertNotNull(vm.state.value)
            val header = assertNotNull(state.header)
            assertNotNull(header.helpButton)
            assertEquals(
                listOf("From Shielded", "From Transparent", "Send to", "Network fee", "You'll receive").size,
                state.items.filterIsInstance<SummaryRowState>().size
            )
            assertTrue(state.items.any { it == DividerState })
            val acknowledgement = state.pinnedItems.filterIsInstance<AcknowledgementState>().single()
            assertFalse(state.primaryButton.isEnabled)

            acknowledgement.checkbox.onClick()
            runCurrent()

            assertTrue(assertNotNull(vm.state.value).primaryButton.isEnabled)
            header.helpButton.onClick()
            verify(exactly = 1) { entry.navigateToHelp() }
        }

    @Test
    fun theQuantumSafeMigrationAmountsHideUnderHideBalances() =
        runTest {
            val vm = tpqVm(tpqMigrationProposal(), mockk(relaxed = true))
            collect(vm)

            val state = assertNotNull(vm.state.value)
            assertEquals(
                listOf(
                    stringRes(Zatoshi(300_000L)).asPrivacySensitive(),
                    stringRes(Zatoshi(10_000_000L)).asPrivacySensitive(),
                    stringRes(R.string.pqMigration_review_yourAddress),
                    stringRes(Zatoshi(20_000L)).asPrivacySensitive(),
                    stringRes(Zatoshi(10_280_000L)).asPrivacySensitive(),
                ),
                state.items.filterIsInstance<SummaryRowState>().map { it.value }
            )
            assertEquals(
                stringRes(R.string.pqMigration_review_move, stringRes(Zatoshi(10_280_000L)).asPrivacySensitive()),
                state.primaryButton.text
            )
        }

    @Test
    fun theQuantumSafeMigrationShieldedRowIgnoresChangeReturnedToTheShieldedPools() =
        runTest {
            val proposal =
                TPQMigrationTransactionProposal(
                    mockk<Proposal> {
                        every { amountDrawnFrom(any()) } returns Zatoshi(0L)
                        every { amountDrawnFrom(TransactionPool.ORCHARD) } returns Zatoshi(5_000_000L)
                        every { totalFeeRequired() } returns Zatoshi(20_000L)
                        every { totalPaymentAmount() } returns Zatoshi(280_000L)
                    }
                )
            val vm = tpqVm(proposal, mockk(relaxed = true))
            collect(vm)

            assertEquals(
                listOf(
                    stringRes(Zatoshi(300_000L)).asPrivacySensitive(),
                    stringRes(R.string.pqMigration_review_yourAddress),
                    stringRes(Zatoshi(20_000L)).asPrivacySensitive(),
                    stringRes(Zatoshi(280_000L)).asPrivacySensitive(),
                ),
                assertNotNull(vm.state.value).items.filterIsInstance<SummaryRowState>().map { it.value }
            )
        }

    @Test
    fun aRegularSendKeepsTheStandardLayout() =
        runTest {
            val vm = vm(metadata = emptyMap())
            collect(vm)

            val state = assertNotNull(vm.state.value)
            assertNull(state.header)
            assertTrue(state.pinnedItems.isEmpty())
        }

    @Test
    fun backBeforeTheFirstStateCancelsTheProposal() =
        runTest {
            val cancelProposalFlow = mockk<CancelProposalFlowUseCase>(relaxed = true)
            val router = mockk<NavigationRouter>(relaxed = true)
            val vm =
                vm(
                    metadata = emptyMap(),
                    currentProposal = flowOf(proposal()),
                    cancelProposalFlow = cancelProposalFlow,
                    navigationRouter = router
                )

            assertNull(vm.state.value)
            assertIs<BackNavigation.BackHandler>(vm.back).onBack()
            runCurrent()

            coVerify(exactly = 1) { cancelProposalFlow(clearSendForm = false) }
            verify(exactly = 0) { router.custom(any()) }
        }

    /** After process death the proposal is gone and the state never comes: back still leaves the screen. */
    @Test
    fun backWithoutAProposalPopsOnlyTheReviewScreen() =
        runTest {
            val cancelProposalFlow = mockk<CancelProposalFlowUseCase>(relaxed = true)
            val block = slot<(NavBackStackEntry?) -> NavigationCommand?>()
            val router = mockk<NavigationRouter> { every { custom(capture(block)) } returns Unit }
            val vm =
                vm(
                    metadata = emptyMap(),
                    currentProposal = flowOf(null),
                    cancelProposalFlow = cancelProposalFlow,
                    navigationRouter = router
                )

            vm.back.onBack()
            runCurrent()

            assertEquals(NavigationCommand.Back, block.captured(entryOf(REVIEW_ROUTE_ID)))
            assertNull(block.captured(entryOf(REVIEW_ROUTE_ID + 1)))
            coVerify(exactly = 0) { cancelProposalFlow(any()) }
        }

    private fun entryOf(routeId: Int) = mockk<NavBackStackEntry> { every { destination.id } returns routeId }

    private fun tpqMigrationProposal() =
        TPQMigrationTransactionProposal(
            mockk<Proposal> {
                every { amountDrawnFrom(any()) } returns Zatoshi(0L)
                every { amountDrawnFrom(TransactionPool.ORCHARD) } returns Zatoshi(300_000L)
                every { amountDrawnFrom(TransactionPool.TRANSPARENT) } returns Zatoshi(10_000_000L)
                every { totalFeeRequired() } returns Zatoshi(20_000L)
                every { totalPaymentAmount() } returns Zatoshi(10_280_000L)
            }
        )

    /**
     * `filterSend` never completes, like the real flow: the VM waits on it for the first send that spends Orchard
     * notes.
     */
    private suspend fun tpqVm(
        proposal: TPQMigrationTransactionProposal,
        entry: TPQMigrationEntry
    ) = ReviewTransactionVM(
        getWalletAccounts = EditAccountFixtures.getWalletAccounts(accounts),
        observeContactByAddress =
            mockk<ObserveContactByAddressUseCase> { every { this@mockk(any()) } returns flowOf(null) },
        observeSelectedWalletAccount =
            mockk<ObserveSelectedWalletAccountUseCase> { every { require() } returns flowOf(zodl) },
        observeProposal =
            mockk<ObserveProposalUseCase> {
                every { filterReview() } returns MutableStateFlow(proposal)
                every { filterSend() } returns flow { awaitCancellation() }
            },
        observeAccountIcon = AccountIconFixtures.useCase(MutableStateFlow(emptyMap())),
        cancelProposalFlow = mockk(relaxed = true),
        getExchangeRate = mockk { every { observe() } returns flowOf(ExchangeRateState.OptedOut) },
        navigationRouter = mockk(relaxed = true),
        submitProposal = mockk(relaxed = true),
        tpqMigrationEntry = entry,
    )

    private fun sender(vm: ReviewTransactionVM) =
        assertNotNull(assertNotNull(vm.state.value).items.filterIsInstance<SenderState>().singleOrNull())

    private suspend fun vm(
        metadata: Map<AccountUuid, MetadataV3>,
        sendProposal: SendTransactionProposal? = null,
        currentProposal: Flow<TransactionProposal?> = emptyFlow(),
        cancelProposalFlow: CancelProposalFlowUseCase = mockk(relaxed = true),
        navigationRouter: NavigationRouter = mockk(relaxed = true)
    ): ReviewTransactionVM {
        val proposal = sendProposal ?: proposal()
        return ReviewTransactionVM(
            getWalletAccounts = EditAccountFixtures.getWalletAccounts(accounts),
            observeContactByAddress =
                mockk<ObserveContactByAddressUseCase> { every { this@mockk(any()) } returns flowOf(null) },
            observeSelectedWalletAccount =
                mockk<ObserveSelectedWalletAccountUseCase> { every { require() } returns flowOf(zodl) },
            observeProposal =
                mockk<ObserveProposalUseCase> {
                    every { filterReview() } returns MutableStateFlow(proposal)
                    every { filterSend() } returns MutableStateFlow(proposal)
                    every { observeNullable() } returns currentProposal
                },
            observeAccountIcon = AccountIconFixtures.useCase(MutableStateFlow(metadata)),
            cancelProposalFlow = cancelProposalFlow,
            getExchangeRate = mockk { every { observe() } returns flowOf(ExchangeRateState.OptedOut) },
            navigationRouter = navigationRouter,
            submitProposal = mockk(relaxed = true),
            tpqMigrationEntry = mockk(relaxed = true),
        )
    }

    private suspend fun proposal(): SendTransactionProposal =
        RegularTransactionProposal(
            destination = WalletAddress.Unified.new(RECIPIENT),
            amount = Zatoshi(1234L),
            memo = Memo(""),
            proposal =
                mockk<Proposal> {
                    every { totalFeeRequired() } returns Zatoshi(1000L)
                    every { usesOrchardInputs() } returns false
                    every { amountDrawnFrom(any()) } returns Zatoshi(0L)
                },
        )

    /** A payment that takes PQ coins: core reports them as a draw from the transparent pool. */
    private suspend fun tpqSpendProposal(
        shieldedDraw: Long,
        usesOrchard: Boolean = false
    ): SendTransactionProposal =
        RegularTransactionProposal(
            destination = WalletAddress.Unified.new(RECIPIENT),
            amount = Zatoshi(1234L),
            memo = Memo(""),
            proposal =
                mockk<Proposal> {
                    every { totalFeeRequired() } returns Zatoshi(1000L)
                    every { usesOrchardInputs() } returns usesOrchard
                    every { amountDrawnFrom(TransactionPool.TRANSPARENT) } returns Zatoshi(5_000L)
                    every { amountDrawnFrom(TransactionPool.ORCHARD) } returns Zatoshi(shieldedDraw)
                    every { amountDrawnFrom(TransactionPool.SAPLING) } returns Zatoshi(0L)
                    every { amountDrawnFrom(TransactionPool.IRONWOOD) } returns Zatoshi(0L)
                },
        )

    @Test
    fun aSendThatUsesTPQFundsShowsTheWarningOnceAndCancelStaysOnTheScreen() =
        runTest {
            val vm = vm(emptyMap(), tpqSpendProposal(shieldedDraw = 0L))
            collect(vm)

            val sheet = assertNotNull(assertNotNull(vm.state.value).orchardWarningSheet)
            assertEquals(stringRes(R.string.pqSpend_warning_title_send), sheet.title)
            assertEquals(stringRes(R.string.pqSpend_warning_message_send), sheet.message)

            sheet.secondaryAction?.onClick()
            runCurrent()

            assertNull(assertNotNull(vm.state.value).orchardWarningSheet)
        }

    @Test
    fun aSendThatUsesShieldedAndTPQFundsSaysPartOfThisSend() =
        runTest {
            val vm = vm(emptyMap(), tpqSpendProposal(shieldedDraw = 2_000L))
            collect(vm)

            val sheet = assertNotNull(assertNotNull(vm.state.value).orchardWarningSheet)
            assertEquals(stringRes(R.string.pqSpend_warning_message_send_part), sheet.message)
        }

    @Test
    fun theWarningOfTPQFundsWinsOverTheOrchardOne() =
        runTest {
            val vm = vm(emptyMap(), tpqSpendProposal(shieldedDraw = 2_000L, usesOrchard = true))
            collect(vm)

            val sheet = assertNotNull(assertNotNull(vm.state.value).orchardWarningSheet)
            assertEquals(stringRes(R.string.pqSpend_warning_title_send), sheet.title)
        }

    @Test
    fun aSendWithoutTPQFundsShowsNoWarning() =
        runTest {
            val vm = vm(emptyMap())
            collect(vm)

            assertNull(assertNotNull(vm.state.value).orchardWarningSheet)
        }

    private fun TestScope.collect(vm: ReviewTransactionVM) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
        runCurrent()
    }

    private companion object {
        const val RECIPIENT = "recipient"
        const val COLOR = 0xFFBE38F3
        val REVIEW_ROUTE_ID = ReviewTransactionArgs.serializer().generateHashCode()
    }
}
