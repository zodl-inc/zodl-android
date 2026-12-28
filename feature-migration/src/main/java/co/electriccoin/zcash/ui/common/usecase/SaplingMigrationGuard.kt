package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.MigrationState
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.WalletBalance
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.toStorageKeyId
import co.electriccoin.zcash.ui.common.provider.HasSeenMigrationCompleteStorageProvider
import co.electriccoin.zcash.ui.common.provider.MigrationUpgradeNoticeStorageProvider
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessageData
import co.electriccoin.zcash.ui.common.repository.readUnreconciledLiveReadout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** The least AVAILABLE Sapling balance, in zatoshi, the Sapling to Ironwood move is offered for. */
const val SAPLING_MIGRATION_MIN_ZATOSHI = 1_000_000L

/**
 * The AVAILABLE Sapling balance, in zatoshi, that a leftover must exceed. Fixed at 0.0001 ZEC, unlike the SDK's dust
 * threshold, which follows the network fee.
 */
const val SAPLING_LEFTOVER_MIN_ZATOSHI = 10_000L

/** Which Sapling balance the caller is about to act on. */
internal enum class SaplingMigrationPurpose {
    /** At least [SAPLING_MIGRATION_MIN_ZATOSHI] available: Home offers to move it. */
    OFFER,

    /** Too little to offer the move, on an account that already holds Ironwood funds: Home offers to lock it. */
    LEFTOVER,

    /** An offer or a leftover: what the review may move. */
    MOVABLE,
}

/** Why the selected account's Sapling balance cannot be acted on right now. */
enum class SaplingMigrationIneligibility {
    /** No account is selected, or the selected one is not the account asked about. */
    NOT_SELECTED,

    /** Only the software Zodl account can move Sapling funds; hardware and view-only accounts cannot. */
    NOT_SOFTWARE_ACCOUNT,
    NOT_SYNCED,

    /** The Sapling or Orchard balance has not loaded, so a celebration or a smaller balance cannot be ruled out. */
    BALANCE_UNKNOWN,
    BELOW_MINIMUM,

    /** The Sapling balance, funds still confirming included, reaches what the move is offered for: not a leftover. */
    ABOVE_LEFTOVER_LIMIT,

    /** The account holds nothing in Ironwood, so there is nothing a leftover could be linked to. */
    NO_IRONWOOD_FUNDS,

    /** The account has an unmined, unexpired migration transaction, or that could not be told. */
    MIGRATION_PENDING,

    /** The engine's migration state could not be read. */
    MIGRATION_STATE_UNKNOWN,

    /** An Orchard migration has started and not finished: split pending, running or in attention. */
    MIGRATION_ACTIVE,

    /** The Orchard migration has something for the user that ranks above an offer: progress, celebration, notice. */
    ORCHARD_MESSAGE_PENDING,

    /** The balance was locked, or the user was told it is too large for one transfer; it has not changed since. */
    STEPPED_ASIDE,
}

/** Thrown by [SaplingMigrationGuard] when the Sapling balance must not be acted on. */
class SaplingMigrationIneligibleException(
    val reason: SaplingMigrationIneligibility
) : IllegalStateException("Sapling migration is not available: $reason")

/**
 * The Sapling to Ironwood decision, a pure function over the account and the Orchard migration's live state. Null
 * when [account]'s AVAILABLE Sapling balance may be acted on for [purpose]; only the balance bounds depend on it.
 *
 * Unknown data never reads as eligible: a missing balance, an unread engine state or an unsynced wallet each answer
 * with a reason. The Orchard migration's offers ("Migrate now" and the residue prompt) rank below the Sapling move,
 * so [orchardMessage] blocks it only when it is something else: a run, its attention, its celebration, its notice.
 */
@Suppress("CyclomaticComplexMethod", "LongParameterList", "ReturnCount")
internal fun saplingMigrationIneligibility(
    account: WalletAccount?,
    accountKeyId: String,
    isFullySynced: Boolean,
    isMigrationStateKnown: Boolean,
    migrationState: MigrationState?,
    orchardBalanceZatoshi: Long?,
    orchardMessage: MigrationHomeMessageData?,
    steppedAsideAtBalanceZatoshi: Long?,
    purpose: SaplingMigrationPurpose = SaplingMigrationPurpose.OFFER,
): SaplingMigrationIneligibility? {
    if (account == null || !account.isSelected || account.sdkAccount.accountUuid.toStorageKeyId() != accountKeyId) {
        return SaplingMigrationIneligibility.NOT_SELECTED
    }
    if (account !is ZodlAccount) return SaplingMigrationIneligibility.NOT_SOFTWARE_ACCOUNT
    if (!isFullySynced) return SaplingMigrationIneligibility.NOT_SYNCED
    val sapling = account.saplingBalance
    if (sapling == null || orchardBalanceZatoshi == null) return SaplingMigrationIneligibility.BALANCE_UNKNOWN
    val available = sapling.available.value
    saplingBalanceIneligibility(sapling, account.ironwoodBalance, purpose)?.let { return it }
    return when {
        !isMigrationStateKnown -> {
            SaplingMigrationIneligibility.MIGRATION_STATE_UNKNOWN
        }

        migrationState.isActiveOrchardMigration() -> {
            SaplingMigrationIneligibility.MIGRATION_ACTIVE
        }

        !orchardMessage.isOrchardOfferOrNone() -> {
            SaplingMigrationIneligibility.ORCHARD_MESSAGE_PENDING
        }

        isStepAsideHeld(steppedAsideAtBalanceZatoshi, available) -> {
            SaplingMigrationIneligibility.STEPPED_ASIDE
        }

        else -> {
            null
        }
    }
}

/**
 * Whether [sapling] is an amount to act on for [purpose], null when it is. A leftover is bounded from below by what is
 * available, as that is what gets locked, and from above by the whole unlocked balance, so that funds still confirming
 * which will reach the offer are never called a leftover. Locked Ironwood funds count as holding Ironwood.
 */
internal fun saplingBalanceIneligibility(
    sapling: WalletBalance,
    ironwood: WalletBalance?,
    purpose: SaplingMigrationPurpose,
): SaplingMigrationIneligibility? {
    val available = sapling.available.value
    val isOffer = available >= SAPLING_MIGRATION_MIN_ZATOSHI
    return when {
        purpose == SaplingMigrationPurpose.OFFER -> {
            SaplingMigrationIneligibility.BELOW_MINIMUM.takeUnless { isOffer }
        }

        purpose == SaplingMigrationPurpose.MOVABLE && isOffer -> {
            null
        }

        available <= SAPLING_LEFTOVER_MIN_ZATOSHI -> {
            SaplingMigrationIneligibility.BELOW_MINIMUM
        }

        sapling.total.value >= SAPLING_MIGRATION_MIN_ZATOSHI -> {
            SaplingMigrationIneligibility.ABOVE_LEFTOVER_LIMIT
        }

        ironwood == null -> {
            SaplingMigrationIneligibility.BALANCE_UNKNOWN
        }

        ironwood.total.value + ironwood.locked.value == 0L -> {
            SaplingMigrationIneligibility.NO_IRONWOOD_FUNDS
        }

        else -> {
            null
        }
    }
}

/**
 * Whether the engine reports an Orchard migration that has started and not finished. Exhaustive over [MigrationState],
 * so a new engine state must be classified here; null (no state read) is not active.
 *
 * [MigrationState.ReadyToPropose] is not active: the SDK reports it for a superseded migration, which is terminal and
 * only allows a replacement to be committed. Nothing moves it on by itself, so blocking on it would block for good.
 */
internal fun MigrationState?.isActiveOrchardMigration(): Boolean =
    when (this) {
        null,
        MigrationState.NotStarted,
        MigrationState.ReadyToPropose,
        MigrationState.Complete -> false

        MigrationState.SplitPendingConfirmation,
        is MigrationState.InProgress,
        is MigrationState.RequiresAttention -> true
    }

/**
 * Whether the Orchard banner payload is absent or only an offer to start migrating ("Migrate now" or the residue
 * prompt), which the Sapling move outranks.
 */
internal fun MigrationHomeMessageData?.isOrchardOfferOrNone(): Boolean =
    this == null ||
        (
            !isRunActive &&
                attentionKind == null &&
                !isReadyToSend &&
                !isInterruptedByNetworkUpgrade &&
                (!isComplete || isResidueOnly)
        )

/** A step-aside holds while the AVAILABLE balance is still the one it was recorded at. */
internal fun isStepAsideHeld(
    steppedAsideAtBalanceZatoshi: Long?,
    availableZatoshi: Long
): Boolean = steppedAsideAtBalanceZatoshi != null && steppedAsideAtBalanceZatoshi == availableZatoshi

/**
 * App-scoped gate for acting on a Sapling balance: re-checks an account before Setup, the leftover screen and Review
 * do, and holds the per-account step-asides in memory only. A step-aside (balance too large for one transfer, or just
 * locked) hides the Sapling banner, letting Home fall through to the Orchard one, until the account's AVAILABLE Sapling
 * balance changes or the process ends; nothing is persisted.
 */
class SaplingMigrationGuard(
    private val accountDataSource: AccountDataSource,
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val getOrchardMigrationSdk: GetOrchardMigrationSdkUseCase,
    private val hasSeenMigrationCompleteStorageProvider: HasSeenMigrationCompleteStorageProvider,
    private val migrationUpgradeNoticeStorageProvider: MigrationUpgradeNoticeStorageProvider,
    private val observePendingMigration: ObservePendingMigrationUseCase,
) {
    private val steppedAside = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Account storage key id to the AVAILABLE Sapling balance, in zatoshi, each step-aside was recorded at. */
    internal val steppedAsideBalances: StateFlow<Map<String, Long>> = steppedAside.asStateFlow()

    /** Hides the Sapling banner for [accountKeyId] until its AVAILABLE Sapling balance differs from [balance]. */
    fun stepAside(
        accountKeyId: String,
        balance: Long
    ) {
        steppedAside.update { it + (accountKeyId to balance) }
    }

    /**
     * Whether a step-aside still holds for [accountKeyId] at [availableZatoshi]; a step-aside recorded at another
     * balance is dropped, so the offer returns even if the balance later comes back to the old figure.
     */
    internal fun isSteppedAside(
        accountKeyId: String,
        availableZatoshi: Long
    ): Boolean {
        val recorded = steppedAside.value[accountKeyId]
        val isHeld = isStepAsideHeld(recorded, availableZatoshi)
        if (recorded != null && !isHeld) {
            steppedAside.update { current ->
                if (current[accountKeyId] == recorded) current - accountKeyId else current
            }
        }
        return isHeld
    }

    /**
     * Returns the selected [ZodlAccount] for [accountKeyId] when it may be offered the move of its Sapling balance now.
     *
     * @throws SaplingMigrationIneligibleException when it may not, unknown data included.
     */
    suspend fun requireEligible(accountKeyId: String): ZodlAccount =
        requireFor(accountKeyId, SaplingMigrationPurpose.OFFER)

    /**
     * Like [requireEligible], for an account whose Sapling balance is a leftover: too small to be offered the move,
     * next to Ironwood funds it could be linked to.
     */
    suspend fun requireLeftover(accountKeyId: String): ZodlAccount =
        requireFor(accountKeyId, SaplingMigrationPurpose.LEFTOVER)

    /** Like [requireEligible], for an account that passes either [requireEligible] or [requireLeftover]. */
    suspend fun requireMovable(accountKeyId: String): ZodlAccount =
        requireFor(accountKeyId, SaplingMigrationPurpose.MOVABLE)

    /**
     * Re-reads everything the decision depends on, the engine state straight from the SDK, and returns the selected
     * [ZodlAccount] for [accountKeyId] when its Sapling balance may be acted on for [purpose] now.
     *
     * The selected account and its balances are read again after every suspending read, so an account switch or a
     * balance change while the SDK and storage are read cannot pass on stale data.
     *
     * @throws SaplingMigrationIneligibleException when it may not, unknown data included.
     */
    @Suppress("ThrowsCount", "LongMethod")
    private suspend fun requireFor(
        accountKeyId: String,
        purpose: SaplingMigrationPurpose
    ): ZodlAccount {
        val readout =
            if (isSelectedZodlAccount(selectedAccount(), accountKeyId)) {
                readOrNull { getOrchardMigrationSdk(accountKeyId)?.readUnreconciledLiveReadout() }
            } else {
                null
            }
        val isUpgradeNoticePending =
            readOrNull { migrationUpgradeNoticeStorageProvider.observePendingForSelected().first() } ?: true
        // Unknown reads as "not seen yet", which keeps a possible celebration ahead of the Sapling move.
        val hasSeenComplete = readOrNull { hasSeenMigrationCompleteStorageProvider.get() } ?: false
        // Read last, so it is the freshest of the suspending reads. Unknown counts as pending.
        val hasNoPendingMigration =
            selectedAccount()
                ?.takeIf { isSelectedZodlAccount(it, accountKeyId) }
                ?.let { selected ->
                    readOrNull { observePendingMigration.requireNone(selected.sdkAccount.accountUuid) }
                } != null
        // No suspension from here on: the account, its balances and the sync status are all read once, now.
        val account = selectedAccount()
        val orchardBalanceZatoshi = account?.orchardBalance?.available?.value
        val orchardMessage =
            migrationMessageFor(
                sdkState = readout?.migrationState,
                snapshot = null,
                hasSeenComplete = hasSeenComplete,
                orchardBalanceZatoshi = orchardBalanceZatoshi,
                isFullySynced = true,
                isUpgradeNoticePending = isUpgradeNoticePending,
            )
        val reason =
            saplingMigrationIneligibility(
                account = account,
                accountKeyId = accountKeyId,
                isFullySynced = walletSnapshotDataSource.observe().value?.status == Synchronizer.Status.SYNCED,
                isMigrationStateKnown = readout != null,
                migrationState = readout?.migrationState,
                orchardBalanceZatoshi = orchardBalanceZatoshi,
                orchardMessage = orchardMessage,
                steppedAsideAtBalanceZatoshi = null,
                purpose = purpose,
            ) ?: run {
                val available = checkNotNull(account?.saplingBalance).available.value
                when {
                    !hasNoPendingMigration -> SaplingMigrationIneligibility.MIGRATION_PENDING
                    isSteppedAside(accountKeyId, available) -> SaplingMigrationIneligibility.STEPPED_ASIDE
                    else -> null
                }
            }
        if (reason != null) throw SaplingMigrationIneligibleException(reason)
        return account as ZodlAccount
    }

    private fun selectedAccount(): WalletAccount? = accountDataSource.allAccounts.value?.firstOrNull { it.isSelected }

    private fun isSelectedZodlAccount(
        account: WalletAccount?,
        accountKeyId: String
    ): Boolean = account is ZodlAccount && account.sdkAccount.accountUuid.toStorageKeyId() == accountKeyId

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun <T> readOrNull(block: suspend () -> T?): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
}
