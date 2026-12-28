package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.IsMigrationTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider

/**
 * Whether an immediate migration proposed for [accountKeyId] must be sent over Tor: the stored global Tor
 * setting is on, even while Tor is off for the app session, or that account's migration-only choice (on unless turned
 * off) is. A storage failure propagates, so nothing is proposed when the answer is unknown. `false` leaves the ordinary
 * global routing in place; it never forces a direct connection.
 */
class IsImmediateMigrationTorRequiredUseCase(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val isMigrationTorEnabledStorageProvider: IsMigrationTorEnabledStorageProvider,
) {
    suspend operator fun invoke(accountKeyId: String): Boolean =
        isTorEnabledStorageProvider.getStored() == true || isMigrationTorEnabledStorageProvider.get(accountKeyId)

    /**
     * For a sweep that shows no migration Tor prompt: only a choice the account actually saved counts, so the
     * default never opts the user into Tor unasked.
     */
    suspend fun withoutPrompt(accountKeyId: String): Boolean =
        isTorEnabledStorageProvider.getStored() == true ||
            isMigrationTorEnabledStorageProvider.getSaved(accountKeyId) == true
}
