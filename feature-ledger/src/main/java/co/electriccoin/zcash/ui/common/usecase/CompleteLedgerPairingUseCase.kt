package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.provider.LedgerAccountBindingProvider
import co.electriccoin.zcash.ui.common.repository.LedgerPairingRepository
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingOutcome
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingRepository
import co.electriccoin.zcash.ui.common.repository.LedgerRepairTargetRepository

/**
 * Stores a Ledger pairing once its address was checked (MOB-3000): the user confirmed that the
 * address appeared on the Ledger's own screen, which is what calling this means, and the device
 * approved an address equal to the expected one ([VerifyLedgerAddressUseCase.showOnDevice]).
 *
 * A pairing to import is stashed for the birthday screens, which import it. A pairing for an account
 * the wallet holds without a binding, or one being paired again, has its binding stored with that
 * account.
 */
class CompleteLedgerPairingUseCase(
    private val ledgerPendingPairingRepository: LedgerPendingPairingRepository,
    private val ledgerPairingRepository: LedgerPairingRepository,
    private val ledgerRepairTargetRepository: LedgerRepairTargetRepository,
    private val ledgerAccountBindingProvider: LedgerAccountBindingProvider,
) {
    /**
     * @throws IllegalStateException if no pairing is waiting, or the device has not approved its
     *         address; nothing is stored then.
     */
    suspend operator fun invoke(): CompleteLedgerPairingResult {
        val pending = checkNotNull(ledgerPendingPairingRepository.get()) { "No Ledger pairing is waiting" }
        check(pending.isAddressApprovedOnDevice) { "The Ledger has not approved the account's address" }
        ledgerPendingPairingRepository.clear()
        return when (val outcome = pending.outcome) {
            LedgerPendingPairingOutcome.Import -> {
                ledgerPairingRepository.set(pending.pairing)
                CompleteLedgerPairingResult.ReadyToImport
            }

            is LedgerPendingPairingOutcome.Rebind -> {
                ledgerPairingRepository.clear()
                ledgerAccountBindingProvider.save(
                    accountUuid = outcome.account.sdkAccount.accountUuid,
                    deviceIdentityEncoding = pending.pairing.binding.deviceIdentity.encoding,
                    zip32AccountIndex = pending.pairing.binding.zip32AccountIndex.index,
                )
                if (outcome.isRepair) {
                    ledgerRepairTargetRepository.clear()
                }
                CompleteLedgerPairingResult.Rebound(outcome.account)
            }
        }
    }
}

sealed interface CompleteLedgerPairingResult {
    /**
     * The pairing is stashed for the birthday screens.
     */
    data object ReadyToImport : CompleteLedgerPairingResult

    /**
     * The pairing's binding is now stored with an account the wallet already held.
     */
    data class Rebound(
        val account: WalletAccount
    ) : CompleteLedgerPairingResult
}
