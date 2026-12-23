package co.electriccoin.zcash.ui.screen.migration.review

import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import kotlinx.serialization.Serializable

/**
 * @property saplingAccountKeyId non-null for the Sapling → Ironwood migration of that Zodl account (the storage key id
 * of its account UUID); null for every Orchard migration. The Sapling migration is IMMEDIATE only.
 */
@Serializable
data class MigrationReviewArgs(
    val mode: MigrationMode,
    val saplingAccountKeyId: String? = null,
) {
    init {
        require(saplingAccountKeyId == null || mode == MigrationMode.IMMEDIATE) {
            "The Sapling migration is IMMEDIATE only"
        }
    }
}
