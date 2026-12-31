package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.ledger.LedgerAccountPairing
import cash.z.ecc.android.sdk.ledger.LedgerBluetoothDevice
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.LedgerDeviceDataSource
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.repository.LedgerPairingRepository
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairing
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingOutcome
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingRepository
import co.electriccoin.zcash.ui.common.repository.LedgerRepairTargetRepository

/**
 * Pairs the ZIP 32 account the user chose on the device. Returns the account the wallet already
 * holds for that viewing key instead, if any — the caller then shows the "Account Already Added"
 * sheet rather than importing a duplicate.
 *
 * Nothing is stored here (MOB-3000). A pairing to import, or one whose binding would be stored with
 * an account the wallet holds without one, is held in [LedgerPendingPairingRepository] until the
 * device has shown the account's address and the user has confirmed it
 * ([VerifyLedgerAddressUseCase], then [CompleteLedgerPairingUseCase]).
 *
 * When the flow pairs an account again ([LedgerRepairTargetRepository] holds its UUID), a Ledger
 * that exports any other viewing key is the wrong Ledger. The wallet holds one Ledger account at
 * most, so a viewing key no Ledger account has while another one exists is the wrong Ledger too;
 * nothing is held for either.
 */
class PairLedgerDeviceUseCase(
    private val ledgerDeviceDataSource: LedgerDeviceDataSource,
    private val ledgerPairingRepository: LedgerPairingRepository,
    private val ledgerPendingPairingRepository: LedgerPendingPairingRepository,
    private val ledgerRepairTargetRepository: LedgerRepairTargetRepository,
    private val accountDataSource: AccountDataSource,
) {
    suspend operator fun invoke(
        device: LedgerBluetoothDevice,
        zip32AccountIndex: Zip32AccountIndex,
    ): PairLedgerDeviceResult {
        ledgerPairingRepository.clear()
        ledgerPendingPairingRepository.clear()
        val pairing = ledgerDeviceDataSource.pair(device, zip32AccountIndex)
        val ledgerAccounts = accountDataSource.getAllAccounts().filterIsInstance<LedgerAccount>()
        val existing = ledgerAccounts.firstOrNull { account -> account.sdkAccount.ufvk == pairing.ufvk.encoding }
        val target = ledgerRepairTargetRepository.get()
        return when {
            target != null -> {
                if (existing != null && existing.sdkAccount.accountUuid == target) {
                    holdForAddressCheck(pairing, device, LedgerPendingPairingOutcome.Rebind(existing, isRepair = true))
                } else {
                    PairLedgerDeviceResult.WrongLedger
                }
            }

            existing == null && ledgerAccounts.isNotEmpty() -> {
                PairLedgerDeviceResult.WrongLedger
            }

            existing == null -> {
                holdForAddressCheck(pairing, device, LedgerPendingPairingOutcome.Import)
            }

            existing.isBound -> {
                PairLedgerDeviceResult.AlreadyAdded(existing)
            }

            else -> {
                holdForAddressCheck(pairing, device, LedgerPendingPairingOutcome.Rebind(existing, isRepair = false))
            }
        }
    }

    private fun holdForAddressCheck(
        pairing: LedgerAccountPairing,
        device: LedgerBluetoothDevice,
        outcome: LedgerPendingPairingOutcome,
    ): PairLedgerDeviceResult {
        ledgerPendingPairingRepository.set(LedgerPendingPairing(pairing, device, outcome))
        return PairLedgerDeviceResult.NeedsAddressCheck
    }
}

sealed interface PairLedgerDeviceResult {
    /**
     * The pairing is held for the address check; nothing is stored until the device has shown the
     * account's address and the user has confirmed it.
     */
    data object NeedsAddressCheck : PairLedgerDeviceResult

    data class AlreadyAdded(
        val account: WalletAccount
    ) : PairLedgerDeviceResult

    /**
     * The Ledger exported a viewing key other than the account being paired again, or a second
     * Ledger's while the wallet already holds one. Nothing was stored or held.
     */
    data object WrongLedger : PairLedgerDeviceResult
}
