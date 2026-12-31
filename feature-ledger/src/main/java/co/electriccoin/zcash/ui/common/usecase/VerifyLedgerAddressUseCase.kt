package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.exception.LedgerException
import co.electriccoin.zcash.ui.common.datasource.LedgerDeviceDataSource
import co.electriccoin.zcash.ui.common.model.LedgerKeyNotFromDeviceException
import co.electriccoin.zcash.ui.common.model.LedgerPairingTimedOutException
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairing
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingRepository

/**
 * The on-device address check of a Ledger pairing (MOB-3000): the address the user compares, and
 * the request that makes the device show its own.
 *
 * A pairing is stored only after the device has approved an address equal to [expectedAddress]
 * and the user has then confirmed that this address appeared on the Ledger's own screen
 * ([CompleteLedgerPairingUseCase]). The device's OK alone is not enough: a peer that is not the
 * user's Ledger can answer the display request itself, so only the user, looking at the device,
 * can tell that the address was shown there.
 */
class VerifyLedgerAddressUseCase(
    private val ledgerDeviceDataSource: LedgerDeviceDataSource,
    private val ledgerPendingPairingRepository: LedgerPendingPairingRepository,
) {
    /**
     * The pairing waiting for its check, or null when there is none, such as after process death.
     */
    fun pending(): LedgerPendingPairing? = ledgerPendingPairingRepository.get()

    /**
     * The addresses the user compares with the device's screen, derived from the exported viewing
     * key: never the address the device replies with.
     *
     * The key must be shaped as the Zcash app exports it, an Orchard item and a P2PKH item, or no
     * address is derived. The device's reply checks only the Orchard item, so a key with its
     * transparent item swapped, added to or left out is refused rather than shown in part: the
     * pairing is dropped and nothing is stored for it.
     *
     * @throws LedgerKeyNotFromDeviceException if the key is not shaped as the Zcash app exports it.
     */
    suspend fun expectedAddresses(pending: LedgerPendingPairing): LedgerExpectedAddresses =
        try {
            LedgerExpectedAddresses(
                shielded = ledgerDeviceDataSource.expectedAddress(pending.pairing.ufvk),
                transparent = ledgerDeviceDataSource.expectedTransparentAddress(pending.pairing.ufvk),
            )
        } catch (e: LedgerException.InvalidInput) {
            ledgerPendingPairingRepository.clear()
            throw LedgerKeyNotFromDeviceException(e)
        }

    /**
     * Asks the device to show the account's address and records the device's approval. A device that
     * replies with another address, a rejection on the device, a lost link and the time limit all
     * throw, and drop the pairing: nothing is stored for it, and the device is paired again from a
     * fresh export.
     *
     * @throws LedgerException.DeviceMismatch if the device replied with another address.
     * @throws LedgerException.UserRejected if the user rejected the address on the device.
     * @throws LedgerPairingTimedOutException if the device took longer than enrollment allows.
     * @throws LedgerException for any other failure.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun showOnDevice(pending: LedgerPendingPairing) {
        try {
            ledgerDeviceDataSource.displayAddress(pending.device, pending.pairing)
        } catch (e: Throwable) {
            ledgerPendingPairingRepository.clear()
            throw e
        }
        ledgerPendingPairingRepository.markAddressApprovedOnDevice(pending)
    }

    /**
     * Drops the pairing: the address did not match, the user stopped, or the check failed for good.
     */
    fun discard() = ledgerPendingPairingRepository.clear()
}

/**
 * @property shielded the Orchard-only unified address the device shows for the account
 * @property transparent the account's external transparent address at index 0, which the device
 *           shows next to it
 */
data class LedgerExpectedAddresses(
    val shielded: String,
    val transparent: String,
)
