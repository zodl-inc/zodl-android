package co.electriccoin.zcash.ui.screen.send

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.ZecSend
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.usecase.CreateProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMaxSendAmountUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.screen.send.model.AmountState
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState
import co.electriccoin.zcash.ui.screen.send.model.SendStage
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlin.test.assertTrue

/**
 * While Review builds the proposal the form is read-only and the Max chip is off (MOB-2999), and a change that still
 * reaches the form, or an account switch, drops the proposal: it never reaches Review and is not shown as a failure.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SendViewModelProposalCreationTest {
    private val accounts = MutableStateFlow<WalletAccount?>(account(uuid = 1, balanceVersion = 0))

    private var isCancelled = false

    private var completed = 0

    private val gate = CompletableDeferred<Unit>()

    private val createProposal =
        mockk<CreateProposalUseCase> {
            coEvery { this@mockk.invoke(any(), any()) } coAnswers {
                try {
                    gate.await()
                    completed++
                } catch (e: kotlinx.coroutines.CancellationException) {
                    isCancelled = true
                    throw e
                }
            }
        }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun whileTheProposalIsBuiltTheFormIsBusy() =
        runTest {
            val vm = vm()
            vm.onRecipientAddressChanged(RecipientAddressState.new("u1recipient", null))
            assertFalse(vm.isCreatingProposal.value)

            vm.review()
            runCurrent()

            assertTrue(vm.isCreatingProposal.value)

            gate.complete(Unit)
            runCurrent()

            assertEquals(1, completed)
            assertFalse(vm.isCreatingProposal.value)
        }

    @Test
    fun aSecondTapWhileTheProposalIsBuiltDoesNothing() =
        runTest {
            val vm = vm()

            vm.review()
            vm.review()
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, completed)
        }

    @Test
    fun aFailureEndsTheBusyStateAndLandsOnTheFailureStage() =
        runTest {
            val failing =
                mockk<CreateProposalUseCase> {
                    coEvery { this@mockk.invoke(any(), any()) } throws RuntimeException("boom")
                }
            val stages = mutableListOf<SendStage>()
            val vm = vm(failing)

            vm.review { stages += it }
            runCurrent()

            assertEquals(listOf<SendStage>(SendStage.SendFailure("boom")), stages)
            assertFalse(vm.isCreatingProposal.value)
        }

    @Test
    fun anEditThatReachesTheFormDropsTheProposalWithoutAFailure() =
        runTest {
            val edits: List<SendViewModel.() -> Unit> =
                listOf(
                    { onRecipientAddressChanged(RecipientAddressState.new("u1other", null)) },
                    { onAmountEdited() },
                    { onMemoChanged("changed") },
                )
            edits.forEachIndexed { index, edit ->
                isCancelled = false
                val stages = mutableListOf<SendStage>()
                val vm = vm()

                vm.review { stages += it }
                runCurrent()
                vm.edit()
                runCurrent()

                assertTrue(isCancelled, "edit $index")
                assertFalse(vm.isCreatingProposal.value, "edit $index")
                assertEquals(emptyList(), stages, "edit $index")
            }
            gate.complete(Unit)
            runCurrent()
            assertEquals(0, completed)
        }

    @Test
    fun theSameMemoOrRecipientAgainDoesNotDropTheProposal() =
        runTest {
            val vm = vm()
            vm.onMemoChanged("memo")
            vm.onRecipientAddressChanged(RecipientAddressState.new("u1recipient", null))

            vm.review()
            runCurrent()
            vm.onMemoChanged("memo")
            vm.onRecipientAddressChanged(RecipientAddressState.new("u1recipient", null))
            runCurrent()

            assertFalse(isCancelled)
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, completed)
        }

    @Test
    fun switchingTheAccountDropsTheProposalButABalanceUpdateDoesNot() =
        runTest {
            val vm = vm()

            vm.review()
            runCurrent()
            accounts.value = account(uuid = 1, balanceVersion = 1)
            runCurrent()
            assertFalse(isCancelled, "a balance update is the same account")
            assertTrue(vm.isCreatingProposal.value)

            accounts.value = account(uuid = 2, balanceVersion = 0)
            runCurrent()

            assertTrue(isCancelled)
            assertFalse(vm.isCreatingProposal.value)
            gate.complete(Unit)
            runCurrent()
            assertEquals(0, completed)
        }

    @Test
    fun afterADroppedProposalReviewCanBeTappedAgain() =
        runTest {
            val vm = vm()
            vm.review()
            runCurrent()
            vm.onAmountEdited()
            runCurrent()

            vm.review()
            runCurrent()

            assertTrue(vm.isCreatingProposal.value)
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, completed)
        }

    private fun SendViewModel.review(setSendStage: (SendStage) -> Unit = {}) =
        onCreateZecSendClick(mockk<ZecSend>(relaxed = true), mockk<AmountState>(relaxed = true), setSendStage)

    private fun account(
        uuid: Byte,
        balanceVersion: Int,
    ) = mockk<WalletAccount>(relaxed = true, name = "account $uuid v$balanceVersion") {
        every { sdkAccount } returns
            mockk<Account> { every { accountUuid } returns AccountUuid.new(ByteArray(16) { uuid }) }
    }

    private fun vm(createProposal: CreateProposalUseCase = this.createProposal) =
        SendViewModel(
            args = Send(),
            exchangeRateRepository = mockk(relaxed = true),
            observeContactByAddress = mockk(relaxed = true),
            observeContactPicked = mockk(relaxed = true),
            createProposal = createProposal,
            observeWalletAccounts = mockk(relaxed = true),
            getSelectedWalletAccount =
                mockk<GetSelectedWalletAccountUseCase> { every { observe() } returns accounts },
            getMaxSendAmount = mockk<GetMaxSendAmountUseCase>(relaxed = true),
            navigateToSelectRecipient = mockk(relaxed = true),
            navigationRouter = mockk<NavigationRouter>(relaxed = true),
            signerCapabilitiesProvider = mockk(relaxed = true),
        )
}
