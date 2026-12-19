package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.exception.LedgerException
import cash.z.ecc.android.sdk.ledger.LedgerAccountBinding
import cash.z.ecc.android.sdk.ledger.LedgerAccountPairing
import cash.z.ecc.android.sdk.ledger.LedgerBluetoothDevice
import cash.z.ecc.android.sdk.ledger.LedgerDeviceIdentity
import cash.z.ecc.android.sdk.ledger.LedgerDeviceModel
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.UnifiedFullViewingKey
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.LedgerDeviceDataSource
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.LedgerPairingTimedOutException
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.provider.LedgerAccountBindingProvider
import co.electriccoin.zcash.ui.common.repository.LedgerPairingRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingOutcome
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingRepositoryImpl
import co.electriccoin.zcash.ui.common.repository.LedgerRepairTargetRepository
import co.electriccoin.zcash.ui.common.repository.LedgerRepairTargetRepositoryImpl
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Pairing stores nothing until the account's address was checked (MOB-3000): the export is held as
 * pending, the device must approve the expected address, and the user must then confirm that it
 * appeared on the Ledger's own screen. Only then is a new account's pairing stashed for the birthday
 * screens, or an existing account's binding stored. A device holding another key, a rejection on the
 * device, a lost link and the time limit drop the pending pairing and store nothing. Pairing an
 * account again, and pairing a second Ledger, report any other viewing key as the wrong Ledger and
 * hold nothing.
 */
class PairLedgerDeviceUseCaseTest {
    private val bindingProvider = mockk<LedgerAccountBindingProvider>(relaxed = true)

    private val firstAccount = Zip32AccountIndex.new(0)

    private val device =
        LedgerBluetoothDevice(
            model = LedgerDeviceModel.NANO_X,
            name = "Ledger Device",
            identifier = "AA:BB",
            rssi = -40,
        )

    private val pairingRepository = LedgerPairingRepositoryImpl()

    private val pendingRepository = LedgerPendingPairingRepositoryImpl()

    @Test
    fun aFreshDeviceIsHeldForTheAddressCheckAndNothingIsStashed() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-new")

            val result = useCase(pairing, existing = emptyList()).invoke(device, firstAccount)

            assertEquals(PairLedgerDeviceResult.NeedsAddressCheck, result)
            assertNull(pairingRepository.get())
            assertSame(pairing, pendingRepository.get()?.pairing)
            assertEquals(device, pendingRepository.get()?.device)
            assertEquals(LedgerPendingPairingOutcome.Import, pendingRepository.get()?.outcome)
            assertFalse(pendingRepository.get()!!.isAddressApprovedOnDevice)
        }

    @Test
    fun aFreshDeviceIsStashedOnlyAfterTheDeviceApprovesAndTheUserConfirms() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-new")
            val dataSource = dataSource(pairing)
            useCase(dataSource, existing = emptyList()).invoke(device, firstAccount)

            verify(dataSource).showOnDevice(pendingRepository.get()!!)
            assertNull(pairingRepository.get(), "the device's OK alone stores nothing")

            val result = complete().invoke()

            assertEquals(CompleteLedgerPairingResult.ReadyToImport, result)
            assertSame(pairing, pairingRepository.get())
            assertNull(pendingRepository.get())
        }

    @Test
    fun theUsersConfirmationWithoutTheDevicesApprovalStoresNothing() =
        runTest {
            useCase(pairing(ufvk = "ufvk-new"), existing = emptyList()).invoke(device, firstAccount)

            assertFailsWith<IllegalStateException> { complete().invoke() }

            assertNull(pairingRepository.get())
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    @Test
    fun aConfirmationWithNothingPendingStoresNothing() =
        runTest {
            assertFailsWith<IllegalStateException> { complete().invoke() }

            assertNull(pairingRepository.get())
        }

    @Test
    fun aDeviceMismatchARejectionOrALostLinkDropsThePairingAndStoresNothing() =
        runTest {
            listOf(
                mockk<LedgerException.DeviceMismatch>(relaxed = true),
                mockk<LedgerException.UserRejected>(relaxed = true),
                mockk<LedgerPairingTimedOutException>(relaxed = true),
                mockk<LedgerException.Disconnected>(relaxed = true),
            ).forEach { failure ->
                val dataSource = dataSource(pairing(ufvk = "ufvk-new"))
                coEvery { dataSource.displayAddress(any(), any()) } throws failure
                useCase(dataSource, existing = emptyList()).invoke(device, firstAccount)

                assertFailsWith<Throwable> { verify(dataSource).showOnDevice(pendingRepository.get()!!) }

                assertNull(pendingRepository.get(), failure.toString())
                assertFailsWith<IllegalStateException> { complete().invoke() }
                assertNull(pairingRepository.get(), failure.toString())
            }
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    @Test
    fun theDeviceIsAskedForTheAddressOfTheAccountItExported() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-new", zip32AccountIndex = 1L)
            val dataSource = dataSource(pairing)
            useCase(dataSource, existing = emptyList()).invoke(device, Zip32AccountIndex.new(1))

            verify(dataSource).showOnDevice(pendingRepository.get()!!)

            coVerify(exactly = 1) { dataSource.displayAddress(device, pairing) }
            assertEquals(Zip32AccountIndex.new(1), pairing.binding.zip32AccountIndex)
        }

    @Test
    fun theAddressesShownAreDerivedFromTheExportedKey() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-new")
            val dataSource = dataSource(pairing)
            useCase(dataSource, existing = emptyList()).invoke(device, firstAccount)

            val addresses = verify(dataSource).expectedAddresses(pendingRepository.get()!!)

            assertEquals(LedgerExpectedAddresses(shielded = "u-ufvk-new", transparent = "t-ufvk-new"), addresses)
            coVerify(exactly = 0) { dataSource.displayAddress(any(), any()) }
        }

    @Test
    fun aDeviceWhoseKeyIsAlreadyImportedReportsTheExistingAccountAndHoldsNothing() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-known")
            val alreadyAdded = ledgerAccount(ufvk = "ufvk-known", bound = true)

            val result = useCase(pairing, existing = listOf(alreadyAdded)).invoke(device, firstAccount)

            assertEquals(PairLedgerDeviceResult.AlreadyAdded(alreadyAdded), result)
            assertNull(pairingRepository.get())
            assertNull(pendingRepository.get())
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    @Test
    fun anImportedAccountWithoutABindingIsReboundOnlyAfterTheAddressCheck() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-known")
            val unbound = ledgerAccount(ufvk = "ufvk-known", bound = false)
            val dataSource = dataSource(pairing)

            val result = useCase(dataSource, existing = listOf(unbound)).invoke(device, firstAccount)

            assertEquals(PairLedgerDeviceResult.NeedsAddressCheck, result)
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }

            verify(dataSource).showOnDevice(pendingRepository.get()!!)
            assertEquals(CompleteLedgerPairingResult.Rebound(unbound), complete().invoke())

            assertNull(pairingRepository.get())
            val accountUuid = unbound.sdkAccount.accountUuid
            coVerify(exactly = 1) {
                bindingProvider.save(
                    accountUuid = accountUuid,
                    deviceIdentityEncoding = IDENTITY,
                    zip32AccountIndex = 0L,
                )
            }
        }

    @Test
    fun aKeystoneAccountWithTheSameKeyIsNotADuplicateLedger() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-shared")
            val keystone =
                KeystoneAccount(
                    sdkAccount = sdkAccount(ufvk = "ufvk-shared"),
                    unifiedAddress = "u",
                    transparentAddress = "t",
                    orchardBalance = null,
                    ironwoodBalance = null,
                    transparentBalance = null,
                    isSelected = false,
                )

            val result = useCase(pairing, existing = listOf(keystone)).invoke(device, firstAccount)

            assertEquals(PairLedgerDeviceResult.NeedsAddressCheck, result)
            assertEquals(LedgerPendingPairingOutcome.Import, pendingRepository.get()?.outcome)
        }

    @Test
    fun aSecondLedgerIsTheWrongLedgerAndHoldsNothing() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-second")
            val first = ledgerAccount(ufvk = "ufvk-first", bound = true)

            val result = useCase(pairing, existing = listOf(first)).invoke(device, firstAccount)

            assertEquals(PairLedgerDeviceResult.WrongLedger, result)
            assertNull(pairingRepository.get())
            assertNull(pendingRepository.get())
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    @Test
    fun pairingTheTargetAgainRebindsItAndClearsTheTargetOnlyAfterTheAddressCheck() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-known")
            val target = ledgerAccount(ufvk = "ufvk-known", bound = false)
            val repairTarget = repairTarget(target)
            val dataSource = dataSource(pairing)

            val result = useCase(dataSource, listOf(target), repairTarget).invoke(device, firstAccount)

            assertEquals(PairLedgerDeviceResult.NeedsAddressCheck, result)
            assertEquals(target.sdkAccount.accountUuid, repairTarget.get(), "the target stays until the check")
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }

            verify(dataSource).showOnDevice(pendingRepository.get()!!)
            assertEquals(CompleteLedgerPairingResult.Rebound(target), complete(repairTarget).invoke())

            assertNull(pairingRepository.get())
            assertNull(repairTarget.get())
            val accountUuid = target.sdkAccount.accountUuid
            coVerify(exactly = 1) {
                bindingProvider.save(
                    accountUuid = accountUuid,
                    deviceIdentityEncoding = IDENTITY,
                    zip32AccountIndex = 0L,
                )
            }
        }

    @Test
    fun aRepairWhoseAddressCheckFailsStoresNothingAndKeepsTheTarget() =
        runTest {
            val target = ledgerAccount(ufvk = "ufvk-known", bound = true)
            val repairTarget = repairTarget(target)
            val dataSource = dataSource(pairing(ufvk = "ufvk-known"))
            val rejected = mockk<LedgerException.UserRejected>(relaxed = true)
            coEvery { dataSource.displayAddress(any(), any()) } throws rejected

            useCase(dataSource, listOf(target), repairTarget).invoke(device, firstAccount)
            assertFailsWith<LedgerException.UserRejected> { verify(dataSource).showOnDevice(pendingRepository.get()!!) }

            assertFailsWith<IllegalStateException> { complete(repairTarget).invoke() }
            assertEquals(target.sdkAccount.accountUuid, repairTarget.get(), "Try again keeps the target")
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    @Test
    fun pairingABoundTargetAgainReplacesItsBindingBecauseTheStoredOneMayBeUnusable() =
        runTest {
            val pairing = pairing(ufvk = "ufvk-known")
            val target = ledgerAccount(ufvk = "ufvk-known", bound = true)
            val repairTarget = repairTarget(target)
            val dataSource = dataSource(pairing)

            useCase(dataSource, listOf(target), repairTarget).invoke(device, firstAccount)
            verify(dataSource).showOnDevice(pendingRepository.get()!!)
            val result = complete(repairTarget).invoke()

            assertEquals(CompleteLedgerPairingResult.Rebound(target), result)
            assertNull(pairingRepository.get())
            val accountUuid = target.sdkAccount.accountUuid
            coVerify(exactly = 1) {
                bindingProvider.save(
                    accountUuid = accountUuid,
                    deviceIdentityEncoding = IDENTITY,
                    zip32AccountIndex = 0L,
                )
            }
        }

    @Test
    fun pairingTheTargetAgainWithAnotherLedgerIsTheWrongLedgerAndImportsNothing() =
        runTest {
            val target = ledgerAccount(ufvk = "ufvk-known", bound = false)
            listOf(listOf(target), emptyList()).forEach { existing ->
                val repairTarget = repairTarget(target)

                val result =
                    useCase(pairing(ufvk = "ufvk-other"), existing, repairTarget)
                        .invoke(device, firstAccount)

                assertEquals(PairLedgerDeviceResult.WrongLedger, result, "existing=${existing.size}")
                assertNull(pairingRepository.get())
                assertNull(pendingRepository.get())
                assertEquals(target.sdkAccount.accountUuid, repairTarget.get(), "Try again keeps the target")
            }
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    @Test
    fun theAccountTheUserChoseIsTheOneExported() =
        runTest {
            val dataSource = dataSource(pairing(ufvk = "ufvk-new"))

            useCase(dataSource, existing = emptyList()).invoke(device, Zip32AccountIndex.new(7))

            coVerify(exactly = 1) { dataSource.pair(device, Zip32AccountIndex.new(7)) }
        }

    /**
     * Pairing an account again exports whichever account the user chose; an index whose viewing key
     * is not the target's is the wrong Ledger, as for any other device.
     */
    @Test
    fun pairingAnAccountAgainExportsTheChosenAccountAndAMismatchIsTheWrongLedger() =
        runTest {
            val target = ledgerAccount(ufvk = "ufvk-known", bound = false, zip32AccountIndex = null)
            val dataSource = dataSource(pairing(ufvk = "ufvk-index-4"))

            val result =
                useCase(dataSource, listOf(target), repairTarget(target))
                    .invoke(device, Zip32AccountIndex.new(4))

            coVerify(exactly = 1) { dataSource.pair(device, Zip32AccountIndex.new(4)) }
            assertEquals(PairLedgerDeviceResult.WrongLedger, result)
            assertNull(pairingRepository.get())
            assertNull(pendingRepository.get())
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    /**
     * The binding stored when an account is paired again carries the index the device exported, not
     * the one the account had before.
     */
    @Test
    fun pairingAnAccountAgainStoresTheIndexItWasPairedAt() =
        runTest {
            val target = ledgerAccount(ufvk = "ufvk-known", bound = false, zip32AccountIndex = null)
            val repairTarget = repairTarget(target)
            val dataSource = dataSource(pairing(ufvk = "ufvk-known", zip32AccountIndex = 4L))

            useCase(dataSource, listOf(target), repairTarget).invoke(device, Zip32AccountIndex.new(4))
            verify(dataSource).showOnDevice(pendingRepository.get()!!)
            val result = complete(repairTarget).invoke()

            assertEquals(CompleteLedgerPairingResult.Rebound(target), result)
            val accountUuid = target.sdkAccount.accountUuid
            coVerify(exactly = 1) {
                bindingProvider.save(
                    accountUuid = accountUuid,
                    deviceIdentityEncoding = IDENTITY,
                    zip32AccountIndex = 4L,
                )
            }
        }

    /**
     * A viewing key that belongs to a Ledger account other than the one being paired again is still
     * the wrong Ledger; neither account's binding is touched.
     */
    @Test
    fun pairingAnAccountAgainWithAnotherAccountsKeyIsTheWrongLedger() =
        runTest {
            val target = ledgerAccount(ufvk = "ufvk-target", bound = false)
            val other = ledgerAccount(ufvk = "ufvk-other", bound = true)
            val repairTarget = repairTarget(target)

            val result =
                useCase(pairing(ufvk = "ufvk-other"), listOf(target, other), repairTarget)
                    .invoke(device, Zip32AccountIndex.new(1))

            assertEquals(PairLedgerDeviceResult.WrongLedger, result)
            assertEquals(target.sdkAccount.accountUuid, repairTarget.get())
            coVerify(exactly = 0) { bindingProvider.save(any(), any(), any()) }
        }

    @Test
    fun aFreshPairingIsStashedWithTheIndexItWasPairedAt() =
        runTest {
            val dataSource = dataSource(pairing(ufvk = "ufvk-new", zip32AccountIndex = 7L))

            useCase(dataSource, existing = emptyList()).invoke(device, Zip32AccountIndex.new(7))
            verify(dataSource).showOnDevice(pendingRepository.get()!!)
            complete().invoke()

            assertEquals(Zip32AccountIndex.new(7), pairingRepository.get()?.binding?.zip32AccountIndex)
        }

    @Test
    fun anEarlierPairingAndAnEarlierPendingOneAreDroppedRatherThanKept() =
        runTest {
            pairingRepository.set(pairing(ufvk = "ufvk-stale"))
            val fresh = pairing(ufvk = "ufvk-fresh")

            useCase(fresh, existing = emptyList()).invoke(device, firstAccount)

            assertNull(pairingRepository.get())
            assertSame(fresh, pendingRepository.get()?.pairing)
        }

    @Test
    fun anApprovalForAnEarlierPendingPairingDoesNotApproveALaterOne() =
        runTest {
            val dataSource = dataSource(pairing(ufvk = "ufvk-first"))
            useCase(dataSource, existing = emptyList()).invoke(device, firstAccount)
            val earlier = pendingRepository.get()!!
            useCase(pairing(ufvk = "ufvk-second"), existing = emptyList()).invoke(device, firstAccount)

            verify(dataSource).showOnDevice(earlier)

            assertFalse(pendingRepository.get()!!.isAddressApprovedOnDevice)
            assertFailsWith<IllegalStateException> { complete().invoke() }
        }

    private fun useCase(
        pairing: LedgerAccountPairing,
        existing: List<WalletAccount>,
        repairTarget: LedgerRepairTargetRepository = LedgerRepairTargetRepositoryImpl(),
    ) = useCase(dataSource(pairing), existing, repairTarget)

    private fun useCase(
        dataSource: LedgerDeviceDataSource,
        existing: List<WalletAccount>,
        repairTarget: LedgerRepairTargetRepository = LedgerRepairTargetRepositoryImpl(),
    ) = PairLedgerDeviceUseCase(
        ledgerDeviceDataSource = dataSource,
        ledgerPairingRepository = pairingRepository,
        ledgerPendingPairingRepository = pendingRepository,
        ledgerRepairTargetRepository = repairTarget,
        accountDataSource =
            mockk<AccountDataSource> {
                coEvery { getAllAccounts() } returns existing
            },
    )

    private fun verify(dataSource: LedgerDeviceDataSource) = VerifyLedgerAddressUseCase(dataSource, pendingRepository)

    private fun complete(repairTarget: LedgerRepairTargetRepository = LedgerRepairTargetRepositoryImpl()) =
        CompleteLedgerPairingUseCase(
            ledgerPendingPairingRepository = pendingRepository,
            ledgerPairingRepository = pairingRepository,
            ledgerRepairTargetRepository = repairTarget,
            ledgerAccountBindingProvider = bindingProvider,
        )

    private fun dataSource(pairing: LedgerAccountPairing) =
        mockk<LedgerDeviceDataSource> {
            coEvery { pair(any(), any()) } returns pairing
            coEvery { displayAddress(any(), any()) } returns Unit
            coEvery { expectedAddress(any()) } answers { "u-" + firstArg<UnifiedFullViewingKey>().encoding }
            coEvery { expectedTransparentAddress(any()) } answers { "t-" + firstArg<UnifiedFullViewingKey>().encoding }
        }

    private fun pairing(
        ufvk: String,
        zip32AccountIndex: Long = 0L,
    ) =
        mockk<LedgerAccountPairing> {
            every { this@mockk.ufvk } returns UnifiedFullViewingKey(ufvk)
            every { binding } returns
                LedgerAccountBinding(
                    deviceIdentity = mockk<LedgerDeviceIdentity> { every { encoding } returns IDENTITY },
                    zip32AccountIndex = Zip32AccountIndex.new(zip32AccountIndex),
                )
        }

    private fun repairTarget(account: LedgerAccount) =
        LedgerRepairTargetRepositoryImpl().apply { set(account.sdkAccount.accountUuid, account.zip32AccountIndex) }

    /**
     * Each viewing key gets its own UUID, so accounts with different keys are different accounts.
     */
    private fun sdkAccount(ufvk: String) =
        mockk<Account> {
            every { accountUuid } returns AccountUuid.new(ByteArray(16) { (it + ufvk.hashCode()).toByte() })
            every { this@mockk.ufvk } returns ufvk
        }

    private fun ledgerAccount(
        ufvk: String,
        bound: Boolean,
        zip32AccountIndex: Zip32AccountIndex? = Zip32AccountIndex.new(0L),
    ) =
        LedgerAccount(
            sdkAccount = sdkAccount(ufvk),
            unifiedAddress = "u",
            transparentAddress = "t",
            orchardBalance = null,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = false,
            deviceIdentity = if (bound) IDENTITY else null,
            zip32AccountIndex = zip32AccountIndex,
        )
}

private const val IDENTITY = "tpk0-identity"
