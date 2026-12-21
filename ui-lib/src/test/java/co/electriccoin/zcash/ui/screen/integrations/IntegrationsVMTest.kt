package co.electriccoin.zcash.ui.screen.integrations

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.gift.FakeGiftNavigator
import co.electriccoin.zcash.ui.common.gift.FakeGiftResources
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMoveState
import co.electriccoin.zcash.ui.common.usecase.GetFlexaStatusUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.GetWalletRestoringStateUseCase
import co.electriccoin.zcash.ui.common.usecase.Status
import co.electriccoin.zcash.ui.design.util.StringResource
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlin.test.assertNull

/**
 * Flexa is unavailable on a hardware wallet, and the explanation names the one the user has. Without
 * Flexa (testnet, or switched off remotely) there is no Flexa notice at all.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IntegrationsVMTest {
    private val sdkAccount = Account.new(AccountUuid.new(ByteArray(16) { it.toByte() }))

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aLedgerAccountGetsTheLedgerWording() =
        runTest {
            val vm = vm(ledger())
            collect(vm)

            assertEquals(
                R.string.integrations_disabled_info_flexa_ledger,
                assertNotNull(vm.state.value?.disabledInfo).resourceId()
            )
        }

    @Test
    fun aKeystoneAccountKeepsTheKeystoneWording() =
        runTest {
            val vm = vm(keystone())
            collect(vm)

            assertEquals(
                R.string.integrations_disabled_info_flexa,
                assertNotNull(vm.state.value?.disabledInfo).resourceId()
            )
        }

    @Test
    fun theSoftwareWalletHasNoDisabledNotice() =
        runTest {
            val vm = vm(zashi())
            collect(vm)

            assertNull(vm.state.value?.disabledInfo)
        }

    @Test
    fun theSheetListsFlexaGiftCardAndMoreButNoHardwareWalletEntry() =
        runTest {
            val vm = vm(zashi())
            collect(vm)

            val items = assertNotNull(vm.state.value).items
            assertEquals(3, items.size)
            assertEquals(R.string.settings_flexa, items[0].title.resourceId())
            assertEquals(FakeGiftResources.integrationsEntryTitle(), items[1].title)
        }

    @Test
    fun withoutFlexaAHardwareWalletGetsNoFlexaNotice() =
        runTest {
            listOf(keystone(), ledger()).forEach { account ->
                val vm = vm(account, Status.UNAVAILABLE)
                collect(vm)

                assertNull(vm.state.value?.disabledInfo)
            }
        }

    @Test
    fun withoutFlexaTheSheetStillListsGiftCardAndMore() =
        runTest {
            val vm = vm(keystone(), Status.UNAVAILABLE)
            collect(vm)

            val items = assertNotNull(vm.state.value).items
            assertEquals(2, items.size)
            assertEquals(FakeGiftResources.integrationsEntryTitle(), items[0].title)
        }

    @Test
    fun postQuantumIsTheFirstRowAndOpensTheMigrationWhenThereIsSomethingToMove() =
        runTest {
            val entry = tpqEntry(TPQMoveState(Zatoshi(0L), hasMovableFunds = true))
            val vm = vm(zashi(), tpqMigrationEntry = entry)
            collect(vm)

            val items = assertNotNull(vm.state.value).items
            assertEquals(4, items.size)
            assertEquals(
                co.electriccoin.zcash.ui.design.R.string.integrations_quantumSafe,
                items[0].title.resourceId()
            )
            assertEquals(true, items[0].isEnabled)

            items[0].onClick?.invoke()
            coVerify(exactly = 1) { entry.navigateToTPQMigration() }
        }

    /**
     * Keystone, Ledger and view-only accounts do not get the PQ migration, so the row is not shown at all; the real
     * entry reports no move state for these accounts.
     */
    @Test
    fun quantumSafeRowIsHiddenForKeystoneAndLedgerAccounts() =
        runTest {
            listOf(keystone(), ledger()).forEach { account ->
                val vm = vm(account, Status.UNAVAILABLE, tpqEntry(null))
                collect(vm)

                val items = assertNotNull(vm.state.value).items
                assertEquals(2, items.size)
                assertEquals(
                    false,
                    items.any {
                        (it.title as? StringResource.ByResource)?.resource ==
                            co.electriccoin.zcash.ui.design.R.string.integrations_quantumSafe
                    }
                )
            }
        }

    @Test
    fun noPostQuantumRowBeforeNu8() =
        runTest {
            val vm = vm(zashi())
            collect(vm)

            assertEquals(3, assertNotNull(vm.state.value).items.size)
        }

    @Test
    fun thePostQuantumRowIsHiddenOnceNothingIsLeftToMove() =
        runTest {
            val vm = vm(zashi(), tpqMigrationEntry = tpqEntry(TPQMoveState(Zatoshi(10L), hasMovableFunds = false)))
            collect(vm)

            assertEquals(3, assertNotNull(vm.state.value).items.size)
        }

    private fun tpqEntry(moveState: TPQMoveState?) =
        mockk<TPQMigrationEntry>(relaxed = true) {
            every { observeMoveState() } returns MutableStateFlow(moveState)
        }

    private fun vm(
        selectedAccount: WalletAccount,
        flexaStatus: Status = Status.DISABLED,
        tpqMigrationEntry: TPQMigrationEntry = tpqEntry(null),
    ) =
        IntegrationsVM(
            getWalletRestoringState =
                mockk<GetWalletRestoringStateUseCase> {
                    every { observe() } returns MutableStateFlow(WalletRestoringState.SYNCING)
                },
            getSelectedWalletAccount =
                mockk<GetSelectedWalletAccountUseCase> {
                    every { observe() } returns MutableStateFlow(selectedAccount)
                },
            getFlexaStatus =
                mockk<GetFlexaStatusUseCase> {
                    every { observe() } returns MutableStateFlow(flexaStatus)
                },
            navigationRouter = mockk<NavigationRouter>(relaxed = true),
            giftNavigator = FakeGiftNavigator(),
            giftResources = FakeGiftResources,
            viewOnlyContent = mockk(relaxed = true),
            tpqMigrationEntry = tpqMigrationEntry,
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
            tpqBalance = TPQBalance.ZERO,
        )

    private fun keystone() =
        KeystoneAccount(
            sdkAccount = sdkAccount,
            unifiedAddress = "u",
            transparentAddress = "t",
            orchardBalance = null,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = true,
        )

    private fun ledger() =
        LedgerAccount(
            sdkAccount = sdkAccount,
            unifiedAddress = "u",
            transparentAddress = "t",
            orchardBalance = null,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = true,
            deviceIdentity = null,
            zip32AccountIndex = Zip32AccountIndex.new(0L),
        )

    private fun TestScope.collect(vm: IntegrationsVM) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
    }

    private fun StringResource.resourceId(): Int = (this as StringResource.ByResource).resource
}
