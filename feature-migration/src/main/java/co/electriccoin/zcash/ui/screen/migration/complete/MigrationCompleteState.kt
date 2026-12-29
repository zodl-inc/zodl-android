package co.electriccoin.zcash.ui.screen.migration.complete

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.migration.MigrationTransferFailureState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * What a finished migration left behind in its source pool and what the user can do with it. The screen names no pool
 * itself: every pool text is part of the state.
 *
 * @property remainder The balance left behind, null when there is none and the screen only reports the result.
 */
data class MigrationCompleteState(
    val title: StringResource,
    val subtitle: StringResource,
    val summary: List<MigrationCompleteSummaryRowState>,
    val remainder: MigrationCompleteRemainderState?,
    val onDone: () -> Unit,
    val onMigrateAnyway: () -> Unit,
    val onLockBalance: () -> Unit,
    val onHelp: () -> Unit,
    val back: BackNavigation,
    val isMigrating: Boolean = false,
    val isLocking: Boolean = false,
    val failureSheet: MigrationTransferFailureState? = null,
) {
    companion object {
        private const val PREVIEW_IRONWOOD = 1_245_800_000L
        private const val PREVIEW_LEFT = 800_000L
        private const val PREVIEW_LOCKED = 500_000L
        private const val PREVIEW_PENDING = 100_000L

        val preview: MigrationCompleteState = previewOrchard(remainingDust = Zatoshi(PREVIEW_LEFT))

        val previewLocked: MigrationCompleteState =
            previewOrchard(remainingDust = Zatoshi(PREVIEW_LEFT), isDustLocked = true)

        val previewNoRemainder: MigrationCompleteState = previewOrchard(remainingDust = null)

        val previewResidueOnly: MigrationCompleteState =
            previewOrchard(remainingDust = Zatoshi(PREVIEW_LEFT), isResidueOnly = true)

        val previewSapling: MigrationCompleteState = previewSapling(isLocked = false)

        val previewSaplingLocked: MigrationCompleteState = previewSapling(isLocked = true)

        /**
         * The Orchard screen. [isResidueOnly] is true for a small leftover balance not tied to an unseen in-app
         * migration celebration ("You've moved to Ironwood" copy, no Transfers and Duration rows), false for the
         * post-migration celebration ("Migration Complete").
         */
        @Suppress("LongParameterList")
        fun createOrchard(
            totalTransferred: Zatoshi,
            remainingDust: Zatoshi?,
            isDustLocked: Boolean,
            transfersProgress: StringResource,
            duration: StringResource,
            isResidueOnly: Boolean,
            onDone: () -> Unit,
            onMigrateAnyway: () -> Unit,
            onLockBalance: () -> Unit,
            onHelp: () -> Unit,
            back: BackNavigation,
            isMigrating: Boolean = false,
            isLocking: Boolean = false,
            failureSheet: MigrationTransferFailureState? = null,
        ) = MigrationCompleteState(
            title =
                stringRes(
                    if (isResidueOnly) {
                        DesignR.string.migrationComplete_residueTitle
                    } else {
                        DesignR.string.migrationComplete_title
                    }
                ),
            subtitle =
                stringRes(
                    if (isResidueOnly) {
                        DesignR.string.migrationComplete_residueSubtitle
                    } else {
                        DesignR.string.migrationComplete_subtitle
                    }
                ),
            summary =
                if (isResidueOnly) {
                    listOfNotNull(
                        row(DesignR.string.migrationComplete_inIronwoodLabel, totalTransferred),
                        remainingDust?.let { row(DesignR.string.migrationComplete_leftInOrchardLabel, it) },
                    )
                } else {
                    listOfNotNull(
                        row(DesignR.string.migrationComplete_totalTransferredLabel, totalTransferred),
                        remainingDust?.let { row(DesignR.string.migrationComplete_remainingDustLabel, it) },
                        MigrationCompleteSummaryRowState(
                            label = stringRes(DesignR.string.migrationComplete_transfersLabel),
                            value = transfersProgress
                        ),
                        MigrationCompleteSummaryRowState(
                            label = stringRes(DesignR.string.migrationComplete_durationLabel),
                            value = duration
                        ),
                    )
                },
            remainder =
                remainingDust?.let {
                    MigrationCompleteRemainderState(
                        isLocked = isDustLocked,
                        offeredTitle = stringRes(DesignR.string.migrationComplete_orchardBalanceRemainingTitle),
                        offeredBody =
                            stringRes(
                                if (isResidueOnly) {
                                    DesignR.string.migrationComplete_residueRecommendationBody
                                } else {
                                    DesignR.string.migrationComplete_orchardBalanceRemainingBody
                                },
                                stringRes(it)
                            ),
                        lockedTitle = stringRes(DesignR.string.migrationComplete_orchardBalanceLockedTitle),
                        lockedBody =
                            stringRes(DesignR.string.migrationComplete_orchardBalanceLockedBody, stringRes(it)),
                    )
                },
            onDone = onDone,
            onMigrateAnyway = onMigrateAnyway,
            onLockBalance = onLockBalance,
            onHelp = onHelp,
            back = back,
            isMigrating = isMigrating,
            isLocking = isLocking,
            failureSheet = failureSheet,
        )

        /** The Sapling leftover screen. [locked] and [pending] get a row only when there are such funds. */
        @Suppress("LongParameterList")
        fun createSapling(
            ironwood: Zatoshi,
            locked: Zatoshi,
            pending: Zatoshi,
            left: Zatoshi,
            isLocked: Boolean,
            onDone: () -> Unit,
            onMigrateAnyway: () -> Unit,
            onLockBalance: () -> Unit,
            onHelp: () -> Unit,
            back: BackNavigation,
            isMigrating: Boolean = false,
            isLocking: Boolean = false,
        ) = MigrationCompleteState(
            title = stringRes(DesignR.string.saplingLeftover_title),
            subtitle = stringRes(DesignR.string.saplingLeftover_subtitle),
            summary =
                listOfNotNull(
                    row(DesignR.string.migrationComplete_inIronwoodLabel, ironwood),
                    row(DesignR.string.saplingLeftover_lockedLabel, locked).takeIf { locked.value > 0L },
                    row(DesignR.string.saplingLeftover_pendingLabel, pending).takeIf { pending.value > 0L },
                    row(DesignR.string.saplingLeftover_leftLabel, left),
                ),
            remainder =
                MigrationCompleteRemainderState(
                    isLocked = isLocked,
                    offeredTitle = stringRes(DesignR.string.saplingLeftover_remainingTitle),
                    offeredBody = stringRes(DesignR.string.saplingLeftover_remainingBody, stringRes(left)),
                    lockedTitle = stringRes(DesignR.string.saplingLeftover_lockedTitle),
                    lockedBody = stringRes(DesignR.string.saplingLeftover_lockedBody, stringRes(left)),
                ),
            onDone = onDone,
            onMigrateAnyway = onMigrateAnyway,
            onLockBalance = onLockBalance,
            onHelp = onHelp,
            back = back,
            isMigrating = isMigrating,
            isLocking = isLocking,
        )

        private fun row(label: Int, value: Zatoshi) =
            MigrationCompleteSummaryRowState(label = stringRes(label), value = stringRes(value))

        private fun previewOrchard(
            remainingDust: Zatoshi?,
            isDustLocked: Boolean = false,
            isResidueOnly: Boolean = false,
        ) = createOrchard(
            totalTransferred = Zatoshi(PREVIEW_IRONWOOD),
            remainingDust = remainingDust,
            isDustLocked = isDustLocked,
            transfersProgress = stringRes("5 of 5 sent"),
            duration = stringRes("~24 hours"),
            isResidueOnly = isResidueOnly,
            onDone = {},
            onMigrateAnyway = {},
            onLockBalance = {},
            onHelp = {},
            back = BackNavigation.PredictiveBack {},
        )

        private fun previewSapling(isLocked: Boolean) =
            createSapling(
                ironwood = Zatoshi(PREVIEW_IRONWOOD),
                locked = Zatoshi(PREVIEW_LOCKED),
                pending = Zatoshi(PREVIEW_PENDING),
                left = Zatoshi(PREVIEW_LEFT),
                isLocked = isLocked,
                onDone = {},
                onMigrateAnyway = {},
                onLockBalance = {},
                onHelp = {},
                back = BackNavigation.PredictiveBack {},
            )
    }
}

data class MigrationCompleteSummaryRowState(
    val label: StringResource,
    val value: StringResource,
)

/** The balance left behind: the recommendation to lock it, or the confirmation once [isLocked]. */
data class MigrationCompleteRemainderState(
    val isLocked: Boolean,
    val offeredTitle: StringResource,
    val offeredBody: StringResource,
    val lockedTitle: StringResource,
    val lockedBody: StringResource,
)
