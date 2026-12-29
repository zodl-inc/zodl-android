package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.screen.migration.battery.MigrationBatteryArgs
import co.electriccoin.zcash.ui.screen.migration.customservertor.MigrationCustomServerTorArgs
import co.electriccoin.zcash.ui.screen.migration.privacy.MigrationPrivacyArgs
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewArgs

/**
 * With global Tor on, IMMEDIATE goes straight to Review on any server, custom ones included: the SDK
 * sends that migration over Tor to whichever endpoint is selected and fails rather than going direct,
 * so there is nothing to opt out of.
 *
 * Otherwise a custom (non-bundled) server gets its own sheet, which continues without Tor. It takes
 * priority over the toggle check below, so AUTOMATIC shows it even with global Tor on. Note
 * this is narrower than "manual mode": manually pinning one of our own bundled servers is still
 * fine for Tor broadcast, so the check is on the endpoint itself, not just automatic-vs-manual.
 *
 * Otherwise, the Tor sheet only has something to offer when Tor isn't already the user's global
 * setting — if it's already on, both migration entry points skip straight past it. What "past it"
 * means depends on mode: IMMEDIATE (called from Setup) goes straight to Confirm Transfer Plan,
 * since there's nothing else between Setup and Review for that path. AUTOMATIC (called from How
 * This Works, ahead of Battery/Notification) goes to the Battery screen next — asked there
 * regardless of the answer, since background delivery is scheduled unconditionally either way.
 *
 * A non-null `saplingAccountKeyId` (Sapling→Ironwood move, IMMEDIATE only) travels through whichever Tor sheet is
 * shown into [MigrationReviewArgs]; the network Tor question is asked exactly as for Orchard.
 *
 * Reads the stored setting: a Tor that is only off for the app session does not change the migration's choice.
 */
class GetMigrationPrivacyOrReviewDestinationUseCase(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val automaticServerRepository: AutomaticServerRepository,
) {
    suspend operator fun invoke(
        mode: MigrationMode,
        saplingAccountKeyId: String? = null,
    ): Any {
        require(saplingAccountKeyId == null || mode == MigrationMode.IMMEDIATE) {
            "The Sapling migration only supports the immediate mode"
        }
        val torAlreadyOn = isTorEnabledStorageProvider.getStored() == true
        val isForcedTorImmediate = mode == MigrationMode.IMMEDIATE && torAlreadyOn
        if (!isForcedTorImmediate && automaticServerRepository.isServerCustom()) {
            return MigrationCustomServerTorArgs(mode = mode, saplingAccountKeyId = saplingAccountKeyId)
        }
        return when (mode) {
            MigrationMode.IMMEDIATE -> {
                if (torAlreadyOn) {
                    MigrationReviewArgs(mode = mode, saplingAccountKeyId = saplingAccountKeyId)
                } else {
                    MigrationPrivacyArgs(mode = mode, saplingAccountKeyId = saplingAccountKeyId)
                }
            }

            MigrationMode.AUTOMATIC -> {
                if (torAlreadyOn) MigrationBatteryArgs else MigrationPrivacyArgs(mode = mode)
            }
        }
    }
}
