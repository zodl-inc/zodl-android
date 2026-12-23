package co.electriccoin.zcash.ui.screen.receive

import androidx.compose.ui.graphics.Color
import cash.z.ecc.android.sdk.model.AccountUuid
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.metadata.MetadataV3
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.usecase.AccountIconFixtures
import co.electriccoin.zcash.ui.common.usecase.AccountIconFixtures.PICKED
import co.electriccoin.zcash.ui.common.usecase.EditAccountFixtures
import co.electriccoin.zcash.ui.common.usecase.GetIsTPQAvailableUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTPQAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ObserveSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.screen.receive.ReceiveAddressState.ColorMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The receive screen's address rows: a view-only account shows its coloured icon, the view-only
 * titles and the hardware-wallet style on its shielded address, while the Zodl account keeps the
 * ZEC icon even once it has a colour.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReceiveVMTest {
    private val allMetadata = MutableStateFlow<Map<AccountUuid, MetadataV3>>(emptyMap())

    private lateinit var tpqMigrationEntry: TPQMigrationEntry

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aViewOnlyAccountReceivesWithItsColoredIconAndViewOnlyTitles() =
        runTest {
            allMetadata.value = mapOf(EditAccountFixtures.viewOnlyUuid to AccountIconFixtures.metadata(Color(PICKED)))

            val items = items(EditAccountFixtures.viewOnly())

            assertEquals(List(2) { AccountIconFixtures.viewOnlyIcon(Color(PICKED)) }, items.map { it.icon })
            assertEquals(listOf(VIEW_ONLY_SHIELDED, VIEW_ONLY_TRANSPARENT), items.map { it.title })
        }

    @Test
    fun theViewOnlyShieldedAddressUsesTheHardwareWalletStyleAndInfoIcon() =
        runTest {
            val (shielded, transparent) = items(EditAccountFixtures.viewOnly())

            assertEquals(ColorMode.HW_WALLET, shielded.colorMode)
            assertEquals(R.drawable.ic_receive_ks_shielded_info, shielded.infoIconButton.icon)
            assertEquals(ColorMode.DEFAULT, transparent.colorMode)
            assertEquals(R.drawable.ic_receive_zcash_info, transparent.infoIconButton.icon)
        }

    @Test
    fun theZodlAccountKeepsTheZecIconEvenWithAColor() =
        runTest {
            allMetadata.value = mapOf(EditAccountFixtures.zodlUuid to AccountIconFixtures.metadata(Color(PICKED)))

            val items = items(EditAccountFixtures.zodl())

            assertEquals(List(2) { imageRes(R.drawable.ic_zec_round_full) }, items.map { it.icon })
            assertEquals(ColorMode.ZASHI, items.first().colorMode)
        }

    @Test
    fun aQuantumSafeCardIsAddedWhenTheTPQAddressIsAvailable() =
        runTest {
            val items = items(EditAccountFixtures.zodl(), tpqAddress = "t1pqaddress")

            assertEquals(3, items.size)
            assertEquals(R.drawable.ic_receive_zcash_info, items.last().infoIconButton.icon)
            assertEquals(false, items.last().isShielded)
        }

    @Test
    fun noQuantumSafeCardWhileTPQIsNotAvailable() =
        runTest {
            assertEquals(2, items(EditAccountFixtures.zodl(), tpqAddress = "t1pqaddress", isTPQAvailable = false).size)
        }

    @Test
    fun theTPQAddressIsNotRequestedWhileTPQIsNotAvailable() =
        runTest {
            items(EditAccountFixtures.zodl(), tpqAddress = "t1pqaddress", isTPQAvailable = false)

            coVerify(exactly = 0) { tpqMigrationEntry.getTPQAddress(any()) }
        }

    @Test
    fun noQuantumSafeCardWithoutATPQAddress() =
        runTest {
            assertEquals(2, items(EditAccountFixtures.zodl()).size)
        }

    @Test
    fun theQuantumSafeCardAppearsOnceTheTPQAddressAnswersAfterAnEarlyNull() =
        runTest {
            val entry =
                mockk<TPQMigrationEntry> {
                    every { isEnabled } returns true
                    coEvery { getTPQAddress(any()) } returnsMany listOf(null, "t1pqaddress")
                }
            val vm = viewModel(EditAccountFixtures.zodl(), entry)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            assertEquals(2, assertNotNull(vm.state.value.items).size)

            testScheduler.advanceTimeBy(1.seconds)
            testScheduler.runCurrent()

            assertEquals(3, assertNotNull(vm.state.value.items).size)
        }

    @Test
    fun theQuantumSafeCardAppearsOnceTheTPQAddressAnswersAfterAnEarlyFailure() =
        runTest {
            val entry =
                mockk<TPQMigrationEntry> {
                    every { isEnabled } returns true
                    coEvery { getTPQAddress(any()) } throws IllegalStateException("the wallet is not ready") andThen
                        "t1pqaddress"
                }
            val vm = viewModel(EditAccountFixtures.zodl(), entry)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            assertEquals(2, assertNotNull(vm.state.value.items).size)

            testScheduler.advanceTimeBy(1.seconds)
            testScheduler.runCurrent()

            assertEquals(3, assertNotNull(vm.state.value.items).size)
        }

    @Test
    fun theTPQAddressIsNotRequestedForeverWhenItNeverComes() =
        runTest {
            val entry =
                mockk<TPQMigrationEntry> {
                    every { isEnabled } returns true
                    coEvery { getTPQAddress(any()) } returns null
                }
            val vm = viewModel(EditAccountFixtures.zodl(), entry)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            testScheduler.advanceTimeBy(10.minutes)
            testScheduler.runCurrent()

            assertEquals(2, assertNotNull(vm.state.value.items).size)
            coVerify(exactly = 8) { entry.getTPQAddress(any()) }
        }

    @Test
    fun theTPQAddressIsNotRequestedForAHardwareOrViewOnlyAccount() =
        runTest {
            assertEquals(2, items(EditAccountFixtures.keystone(), tpqAddress = "t1pqaddress").size)
            assertEquals(2, items(EditAccountFixtures.viewOnly(), tpqAddress = "t1pqaddress").size)

            coVerify(exactly = 0) { tpqMigrationEntry.getTPQAddress(any()) }
        }

    @Test
    fun switchingAccountsAsksForTheNewAccountsAddressAndNeverShowsTheOldOne() =
        runTest {
            val first = EditAccountFixtures.zodl()
            val second = first.copy(sdkAccount = EditAccountFixtures.sdkAccount(id = 5))
            val secondAddress = CompletableDeferred<String?>()
            val entry =
                mockk<TPQMigrationEntry> {
                    every { isEnabled } returns true
                    coEvery { getTPQAddress(first) } returns "t1pqfirst"
                    coEvery { getTPQAddress(second) } coAnswers { secondAddress.await() }
                }
            val accounts = MutableStateFlow<WalletAccount>(first)
            val vm = viewModel(accounts, entry)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
            assertEquals(3, assertNotNull(vm.state.value.items).size)

            accounts.value = second

            assertEquals(2, assertNotNull(vm.state.value.items).size)

            secondAddress.complete("t1pqsecond")

            assertEquals(3, assertNotNull(vm.state.value.items).size)
            coVerify(exactly = 1) { entry.getTPQAddress(first) }
            coVerify(exactly = 1) { entry.getTPQAddress(second) }
        }

    @Test
    fun aBalanceUpdateOfTheSameAccountDoesNotAskForTheAddressAgain() =
        runTest {
            val account = EditAccountFixtures.zodl()
            val entry =
                mockk<TPQMigrationEntry> {
                    every { isEnabled } returns true
                    coEvery { getTPQAddress(any()) } returns "t1pqaddress"
                }
            val accounts = MutableStateFlow<WalletAccount>(account)
            val vm = viewModel(accounts, entry)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

            accounts.value = account.copy(transparentAddress = "t-rotated")

            assertEquals(3, assertNotNull(vm.state.value.items).size)
            coVerify(exactly = 1) { entry.getTPQAddress(any()) }
        }

    private fun TestScope.items(
        account: WalletAccount,
        tpqAddress: String? = null,
        isTPQAvailable: Boolean = true
    ): List<ReceiveAddressState> {
        tpqMigrationEntry =
            mockk {
                every { isEnabled } returns (tpqAddress != null)
                coEvery { getTPQAddress(any()) } returns tpqAddress
            }
        val vm = viewModel(account, tpqMigrationEntry, isTPQAvailable)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
        return assertNotNull(vm.state.value.items)
    }

    private fun viewModel(
        account: WalletAccount,
        tpqMigrationEntry: TPQMigrationEntry,
        isTPQAvailable: Boolean = true
    ) = viewModel(flowOf(account), tpqMigrationEntry, isTPQAvailable)

    private fun viewModel(
        accounts: Flow<WalletAccount>,
        tpqMigrationEntry: TPQMigrationEntry,
        isTPQAvailable: Boolean = true
    ): ReceiveVM {
        val observeSelectedWalletAccount =
            mockk<ObserveSelectedWalletAccountUseCase> {
                every { require() } returns accounts
            }
        val vm =
            ReceiveVM(
                observeSelectedWalletAccount = observeSelectedWalletAccount,
                copyToClipboard = mockk(relaxed = true),
                navigationRouter = mockk(relaxed = true),
                navigateToRequestZec = mockk(relaxed = true),
                viewOnlyContent =
                    mockk<ViewOnlyContent> {
                        every { receiveShieldedTitle } returns VIEW_ONLY_SHIELDED
                        every { receiveTransparentTitle } returns VIEW_ONLY_TRANSPARENT
                    },
                observeAccountIcon = AccountIconFixtures.useCase(allMetadata),
                tpqMigrationEntry = tpqMigrationEntry,
                getTPQAddress =
                    GetTPQAddressUseCase(
                        observeSelectedWalletAccount = observeSelectedWalletAccount,
                        isTPQAvailable =
                            mockk<GetIsTPQAvailableUseCase> {
                                every { observe() } returns flowOf(isTPQAvailable)
                            },
                        tpqMigrationEntry = tpqMigrationEntry,
                    ),
            )
        return vm
    }
}

/**
 * Resource-backed texts: mockk cannot return the inline `StringResource.ByString` from a mocked
 * interface property.
 */
private val VIEW_ONLY_SHIELDED = StringResource.ByResource(resource = 1, args = emptyList())

private val VIEW_ONLY_TRANSPARENT = StringResource.ByResource(resource = 2, args = emptyList())
