package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.ledger.LedgerAccountPairing
import cash.z.ecc.android.sdk.ledger.LedgerBluetoothDevice
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * A pairing the Ledger exported but whose address the user has not checked on the device yet.
 *
 * Nothing is stored for it until the device has shown the account's address and the user has
 * confirmed that it matched (MOB-3000): an exported viewing key alone does not prove that the
 * device on the other end of the link holds it.
 *
 * @property device the Ledger the pairing came from, which is asked to show the address
 * @property outcome what the pairing does once it is checked
 * @property isAddressApprovedOnDevice whether the device approved an address equal to the one the
 *           SDK derives from [pairing]'s viewing key; set only by the address check
 */
data class LedgerPendingPairing(
    val pairing: LedgerAccountPairing,
    val device: LedgerBluetoothDevice,
    val outcome: LedgerPendingPairingOutcome,
    val isAddressApprovedOnDevice: Boolean = false,
)

sealed interface LedgerPendingPairingOutcome {
    /**
     * A Ledger account the wallet does not hold yet: the pairing goes on to the birthday screens
     * and is imported there.
     */
    data object Import : LedgerPendingPairingOutcome

    /**
     * An account the wallet already holds, without a Ledger binding or being paired again: the
     * pairing's binding is stored with it.
     */
    data class Rebind(
        val account: LedgerAccount,
        val isRepair: Boolean,
    ) : LedgerPendingPairingOutcome
}

/**
 * Holds [LedgerPendingPairing] between the export and the address check, and nothing longer. In
 * memory only, like [LedgerPairingRepository]: process death empties it, and the check then sends
 * the user back to the start of the flow.
 */
interface LedgerPendingPairingRepository {
    fun get(): LedgerPendingPairing?

    fun set(pending: LedgerPendingPairing)

    /**
     * Records that the device approved the expected address, if [pending] is still the one held.
     */
    fun markAddressApprovedOnDevice(pending: LedgerPendingPairing)

    fun clear()
}

class LedgerPendingPairingRepositoryImpl : LedgerPendingPairingRepository {
    private val pending = MutableStateFlow<LedgerPendingPairing?>(null)

    override fun get(): LedgerPendingPairing? = pending.value

    override fun set(pending: LedgerPendingPairing) = this.pending.update { pending }

    override fun markAddressApprovedOnDevice(pending: LedgerPendingPairing) =
        this.pending.update { current ->
            if (current != null && current.pairing === pending.pairing) {
                current.copy(isAddressApprovedOnDevice = true)
            } else {
                current
            }
        }

    override fun clear() = pending.update { null }
}
