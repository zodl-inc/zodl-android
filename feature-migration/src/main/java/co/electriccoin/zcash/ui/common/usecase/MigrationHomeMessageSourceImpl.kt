@file:Suppress("TooManyFunctions")

package co.electriccoin.zcash.ui.common.usecase

import android.content.Context
import cash.z.ecc.android.sdk.AttentionReason
import cash.z.ecc.android.sdk.MigrationBlocker
import cash.z.ecc.android.sdk.MigrationState
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.migration.MigrationHomeMessageSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.LiveMigrationSnapshot
import co.electriccoin.zcash.ui.common.model.migration.MIGRATION_DUST_THRESHOLD_ZATOSHI
import co.electriccoin.zcash.ui.common.model.migration.MIGRATION_RESIDUAL_MIN_ZATOSHI
import co.electriccoin.zcash.ui.common.model.migration.MigrationAttentionKind
import co.electriccoin.zcash.ui.common.model.migration.MigrationTransferBlocker
import co.electriccoin.zcash.ui.common.model.migration.affectedTransferIndices
import co.electriccoin.zcash.ui.common.model.migration.toMigrationRangeText
import co.electriccoin.zcash.ui.common.model.migration.toUiKind
import co.electriccoin.zcash.ui.common.model.toStorageKeyId
import co.electriccoin.zcash.ui.common.provider.HasSeenMigrationCompleteStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsBackgroundExecutionAvailableProvider
import co.electriccoin.zcash.ui.common.provider.MigrationUpgradeNoticeStorageProvider
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessageData
import co.electriccoin.zcash.ui.common.repository.SaplingLeftoverHomeMessageData
import co.electriccoin.zcash.ui.common.repository.SaplingMigrationHomeMessageData
import co.electriccoin.zcash.ui.design.util.getString
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.home.HomeMessageState
import co.electriccoin.zcash.ui.screen.home.migration.MigrationBannerPhase
import co.electriccoin.zcash.ui.screen.home.migration.MigrationMessageState
import co.electriccoin.zcash.ui.screen.migration.complete.MigrationCompleteArgs
import co.electriccoin.zcash.ui.screen.migration.invalid.MigrationTransferInvalidArgs
import co.electriccoin.zcash.ui.screen.migration.progress.MigrationProgressArgs
import co.electriccoin.zcash.ui.screen.migration.saplingleftover.SaplingLeftoverArgs
import co.electriccoin.zcash.ui.screen.migration.setup.MigrationSetupArgs
import co.electriccoin.zcash.ui.screen.migration.setup.SaplingMigrationSetupArgs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlin.time.Clock
import kotlin.time.Instant
import co.electriccoin.zcash.ui.design.R as DesignR

private const val PERCENT_MULTIPLIER = 100

/**
 * The Orchard banner payload [data], whether the Orchard balance it was decided on had loaded yet, and the Sapling
 * offer [sapling] or, for a balance too small for it, the leftover [saplingLeftover], either of which Home shows
 * instead when present. [data] alone decides [MigrationHomeMessageSourceImpl.entry]. [isStartOffer] is true when [data]
 * only offers to start a new Orchard migration. A [saplingClaim] with [SaplingClaim.mayHaveFunds], but neither Sapling
 * payload, means one is not ruled out yet, so Home does not offer to start the Orchard one in the meantime, unless
 * [MigrationHomeMessageSourceImpl.isRuledOut] says that the last sync did.
 * [activeRunAccountKeyId] is the account with an Orchard migration under way, null when there is none.
 */
private data class Banner(
    val data: MigrationHomeMessageData?,
    val isBalanceLoaded: Boolean,
    val sapling: SaplingMigrationHomeMessageData? = null,
    val saplingLeftover: SaplingLeftoverHomeMessageData? = null,
    val isStartOffer: Boolean = false,
    val saplingClaim: SaplingClaim? = null,
    val activeRunAccountKeyId: String? = null,
) {
    /** What Home shows. */
    val message: MigrationHomeMessage? get() = sapling ?: saplingLeftover ?: data

    fun withoutSapling() = copy(sapling = null, saplingLeftover = null)

    /** Drops what would start a new migration from either pool; an existing run keeps its banner. */
    fun withoutStartOffers() = withoutSapling().copy(data = data.takeUnless { isStartOffer })
}

/**
 * A software account's Sapling funds, which rank ahead of starting an Orchard migration if [mayHaveFunds].
 * [totalZatoshi] is the whole unlocked balance. [isUnconfirmedLeftover] is true when they are a leftover only if what
 * the wallet, not synced yet, reports as pending turns out to be available.
 */
private data class SaplingClaim(
    val accountKeyId: String,
    val availableZatoshi: Long?,
    val totalZatoshi: Long?,
    val isFullySynced: Boolean,
    val mayHaveFunds: Boolean,
    val isUnconfirmedLeftover: Boolean,
)

/** The banner phase + title/subtitle override for one [MigrationMessageState] — replaces an
 * anonymous [Triple] so each field is named at the call site instead of positional. */
private data class BannerCopy(
    val phase: MigrationBannerPhase,
    val title: String?,
    val subtitle: String?,
)

/**
 * The home-banner source, fully LIVE off the engine — no plan cache anywhere (see
 * `spec/2026-07-30-plan-cache-elimination-proposal.md`): counts come from the engine's transfer
 * states (crossings-only, sent = done), phase decisions from the engine's [MigrationState] × the
 * live Orchard balance. The only persisted inputs are genuine UX flags (hasSeenComplete).
 */
class MigrationHomeMessageSourceImpl(
    private val context: Context,
    private val accountDataSource: AccountDataSource,
    private val getOrchardMigrationSdk: GetOrchardMigrationSdkUseCase,
    private val observeMigrationLiveReadout: ObserveMigrationLiveReadoutUseCase,
    private val getOrchardBalance: GetOrchardBalanceUseCase,
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val hasSeenMigrationCompleteStorageProvider: HasSeenMigrationCompleteStorageProvider,
    private val isBackgroundExecutionAvailableProvider: IsBackgroundExecutionAvailableProvider,
    private val navigationRouter: NavigationRouter,
    private val migrationUpgradeNoticeStorageProvider: MigrationUpgradeNoticeStorageProvider,
    private val saplingMigrationGuard: SaplingMigrationGuard,
    private val observePendingMigration: ObservePendingMigrationUseCase,
) : MigrationHomeMessageSource {
    /**
     * The newest decision [observe] made. Home shows it with a delay, so a tap is checked against this one rather than
     * only against the payload the tapped banner was built from.
     */
    @Volatile
    private var latestBanner: Banner? = null

    /**
     * Account storage key id to the unlocked Sapling balance, in zatoshi, that the account's last fully synced read
     * found nothing to act on in. Every new block takes the wallet through a sync, during which funds still confirming
     * may count as available; while the balance is this one, they are known not to.
     */
    private val ruledOutSaplingBalances = MutableStateFlow<Map<String, Long>>(emptyMap())

    override fun observe(): Flow<MigrationHomeMessage?> =
        observeHomeBanner()
            .onEach { latestBanner = it }
            .map { it.message }

    /**
     * [observeBanner] with the Sapling payloads dropped while the user's step-aside holds for the balance, so Home
     * falls through to the Orchard banner and returns to Sapling once the AVAILABLE Sapling balance changes. Otherwise,
     * while a Sapling payload is not ruled out but cannot be shown, the Orchard start offer is held back.
     *
     * The step-aside is checked at every balance, also one with nothing to act on, so that it ends there and a later
     * deposit of the same amount is offered again.
     */
    private fun observeHomeBanner(): Flow<Banner> =
        combine(
            observeBanner(isGatedOnPending = true),
            saplingMigrationGuard.steppedAsideBalances
        ) { banner, _ ->
            val claim = banner.saplingClaim
            claim?.let(::recordSyncedVerdict)
            val isSteppedAside = claim != null && saplingMigrationGuard.isSteppedAside(claim)
            when {
                claim == null || !claim.mayHaveFunds || isRuledOut(claim) -> banner
                isSteppedAside -> banner.withoutSapling()
                banner.sapling == null && banner.saplingLeftover == null -> banner.withoutStartOffers()
                else -> banner
            }
        }

    private fun recordSyncedVerdict(claim: SaplingClaim) {
        if (!claim.isFullySynced) return
        val ruledOutAt = claim.totalZatoshi.takeUnless { claim.mayHaveFunds }
        ruledOutSaplingBalances.update {
            if (ruledOutAt == null) it - claim.accountKeyId else it + (claim.accountKeyId to ruledOutAt)
        }
    }

    /** Whether the last fully synced read already told that [claim]'s pending funds are not a leftover. */
    private fun isRuledOut(claim: SaplingClaim): Boolean =
        claim.isUnconfirmedLeftover &&
            claim.totalZatoshi != null &&
            ruledOutSaplingBalances.value[claim.accountKeyId] == claim.totalZatoshi

    /**
     * Where an entry into the Orchard migration lands right now, decided by [migrationEntryOf] on the banner payload.
     * The Orchard balance starts out unloaded, and without it the celebration and residue banners cannot be told
     * apart from no banner at all, so this waits for a payload, or for the balance to load, before deciding. The
     * balance loads with the synchronizer's first balance snapshot, which the PQ Edit Amount drawer offering this entry
     * has already waited for. An account that cannot migrate has no banner and resolves at once. A pending migration
     * does not change where the entry lands: the destination screens have to refuse to start a new one themselves.
     */
    internal suspend fun entry(): Any =
        observeBanner(isGatedOnPending = false)
            .first { it.data != null || it.isBalanceLoaded }
            .let { migrationEntryOf(it.data) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeBanner(isGatedOnPending: Boolean): Flow<Banner> =
        accountDataSource.selectedAccount.flatMapLatest { account ->
            if (account == null || !account.isSpendable) {
                return@flatMapLatest flowOf(Banner(data = null, isBalanceLoaded = true))
            }
            val accountKeyId = account.sdkAccount.accountUuid.toStorageKeyId()
            combine(
                hasSeenMigrationCompleteStorageProvider.observe(),
                // Published by MigrationLiveDriverImpl's own loop (2026-08-07) instead of this
                // source independently calling getMigrationState()/getMigrationTransferStates()/
                // hasOverdueTransfers() on its own 15s poll — those three are on the SDK's
                // mutex-gated `logged` lane or otherwise share its single-threaded DB I/O executor
                // with the live driver's own prove/broadcast work, which produced a live-reproduced
                // ~10-16s Home-banner load delay (2026-08-06/07 investigation). See the
                // repository's own kdoc.
                observeMigrationLiveReadout(accountKeyId),
                // Observed, not one-shot: after an IMMEDIATE migration (a plain send-max sweep that
                // never touches the engine) the balance is the only input that can hide the
                // "Migrate required" banner once the Orchard funds are spent.
                getOrchardBalance.observe(),
                // Mirrors HomeVM's isSyncComplete (iOS: SmartBannerStore.isSyncComplete) — the
                // RESIDUE branch below reads a live balance/migratable-total pair that can
                // disagree with each other mid-sync (two different queries against the same,
                // still-changing DB), so it must not fire until the wallet has caught up with
                // the chain tip. See MOB-1750 mid-sync race investigation.
                walletSnapshotDataSource.observe(),
                migrationUpgradeNoticeStorageProvider.observePendingForSelected(),
            ) { hasSeenComplete, readout, orchardBalance, walletSnapshot, isUpgradeNoticePending ->
                val isFullySynced = walletSnapshot?.status == Synchronizer.Status.SYNCED
                // Every new block takes a synced wallet through SYNCING, so the Sapling banner must not wait for
                // SYNCED, or Home flips to the Orchard offer each time. Acting on it still does, in the guard.
                val isSaplingBannerSyncReady =
                    when (walletSnapshot?.status) {
                        null,
                        Synchronizer.Status.STOPPED,
                        Synchronizer.Status.INITIALIZING -> false

                        else -> true
                    }
                val sdkState = readout?.migrationState
                val states = readout?.states
                val snapshot =
                    states?.let {
                        migrationSnapshotFrom(
                            states = it,
                            estimatedTip = if (readout.estimatedTip >= 0) readout.estimatedTip else it.tipHeight,
                            secondsPerBlock = readout.estimatedSecondsPerBlock,
                            nu7ActivationHeight = readout.nu7ActivationHeight,
                        )
                    }
                // UNPROVABLE ANCHOR → immediate, deterministic "Update migration plan" attention
                // banner (decision 2026-07-30: user-driven — the user must SEE the bad state as
                // soon as it is known). The SDK synthesizes MigrationBlocker.UNPROVABLE_ANCHOR
                // from the engine's late-dependency guard.
                // TODO [#0]: remove this once the engine's UnprovableAnchor synthesis is retired.
                val hasUnprovable = states?.transfers?.any { it.blocker == MigrationBlocker.UNPROVABLE_ANCHOR } == true
                if (snapshot != null && hasUnprovable) {
                    return@combine Banner(
                        data =
                            MigrationHomeMessageData(
                                isRunActive = true,
                                completedCount = snapshot.completedCount,
                                totalCount = snapshot.totalCount,
                                attentionKind = MigrationAttentionKind.PLAN_UPDATE,
                            ),
                        isBalanceLoaded = orchardBalance != null,
                    )
                }
                // Only computed when actually needed (RequiresAttention) — an extra snapshot
                // read on every other state would be wasted work.
                val (attentionKind, attentionRangeText) =
                    (sdkState as? MigrationState.RequiresAttention)?.let { requiresAttention ->
                        attentionInfoFor(requiresAttention.reason, snapshot)
                    } ?: (null to null)
                // Effectively constant for a plan's lifetime — not worth coupling to the hot
                // readout above (MigrationTransferStateRepository's own kdoc) — but still a real
                // SDK call, guarded the same way as everything else here.
                val dustThreshold =
                    runCatching { getOrchardMigrationSdk().migrationDustThresholdZatoshi() }
                        .getOrDefault(MIGRATION_DUST_THRESHOLD_ZATOSHI)
                // Kris Nuttycombe's per-note dust total (Slack, MOB-1750 follow-up): sum of each
                // spendable Orchard note's value net of MARGINAL_FEE, not the raw aggregate
                // balance — a wallet can hold a raw balance above dustThreshold made up entirely
                // of notes too small individually to be worth spending. Falls back to the raw
                // balance (old behavior) if the SDK call fails, same guard shape as dustThreshold.
                val orchardBalanceZatoshi = orchardBalance?.value
                val migratableOrchardTotal =
                    runCatching { getOrchardMigrationSdk().migratableOrchardTotal() }
                        .getOrDefault(orchardBalanceZatoshi ?: 0L)
                val orchardData =
                    migrationMessageFor(
                        sdkState = sdkState,
                        snapshot = snapshot,
                        hasSeenComplete = hasSeenComplete,
                        orchardBalanceZatoshi = orchardBalanceZatoshi,
                        migratableOrchardTotalZatoshi = migratableOrchardTotal,
                        dustThresholdZatoshi = dustThreshold,
                        isFullySynced = isFullySynced,
                        isBackgroundExecutionAvailable = isBackgroundExecutionAvailableProvider.isAvailable(),
                        hasOverdueTransfers = readout?.hasOverdueTransfers ?: false,
                        attentionKind = attentionKind,
                        attentionRangeText = attentionRangeText,
                        isUpgradeNoticePending = isUpgradeNoticePending,
                    )
                Banner(
                    data = orchardData,
                    isBalanceLoaded = orchardBalanceZatoshi != null,
                    sapling =
                        saplingMigrationMessageFor(
                            account = account,
                            accountKeyId = accountKeyId,
                            isFullySynced = isSaplingBannerSyncReady,
                            isMigrationStateKnown = readout != null,
                            migrationState = sdkState,
                            orchardBalanceZatoshi = orchardBalanceZatoshi,
                            orchardMessage = orchardData,
                        )?.copy(isActionable = isFullySynced),
                    saplingLeftover =
                        saplingLeftoverMessageFor(
                            account = account,
                            accountKeyId = accountKeyId,
                            isFullySynced = isSaplingBannerSyncReady,
                            isMigrationStateKnown = readout != null,
                            migrationState = sdkState,
                            orchardBalanceZatoshi = orchardBalanceZatoshi,
                            orchardMessage = orchardData,
                        )?.copy(isActionable = isFullySynced),
                    // An active run stays reachable even while its banner reads like an offer (unsigned schedule).
                    isStartOffer = orchardData.isOrchardOfferOrNone() && !sdkState.isActiveOrchardMigration(),
                    saplingClaim = account.saplingClaim(isFullySynced),
                    activeRunAccountKeyId = accountKeyId.takeIf { sdkState.isActiveOrchardMigration() },
                )
            }.withPendingMigrationGate(account.sdkAccount.accountUuid.takeIf { isGatedOnPending })
        }

    /**
     * Offers stay hidden until [accountUuid] is known to have no pending migration; the rest is never delayed. A null
     * [accountUuid] leaves the banner ungated.
     */
    private fun Flow<Banner>.withPendingMigrationGate(accountUuid: AccountUuid?): Flow<Banner> {
        if (accountUuid == null) return this
        return combine(this, observePendingMigration(accountUuid).onStart { emit(null) }) { banner, hasPending ->
            if (hasPending == false) banner else banner.withoutStartOffers()
        }.distinctUntilChanged()
    }

    override fun createMessageState(data: MigrationHomeMessage): HomeMessageState =
        when (data) {
            is SaplingMigrationHomeMessageData -> createSaplingMessageState(data)
            is SaplingLeftoverHomeMessageData -> createSaplingLeftoverMessageState(data)
            else -> createOrchardMessageState(data as MigrationHomeMessageData)
        }

    private fun createOrchardMessageState(data: MigrationHomeMessageData): HomeMessageState {
        val percent =
            if (data.totalCount > 0) {
                (data.completedCount * PERCENT_MULTIPLIER) / data.totalCount
            } else {
                0
            }
        // Spec §6.2/§6.3 — takes priority over the ordinary phases below: a plan needing
        // re-confirmation is more actionable than its last-known progress/completion state.
        val bannerCopy =
            when (data.attentionKind) {
                MigrationAttentionKind.PLAN_UPDATE -> {
                    BannerCopy(MigrationBannerPhase.ATTENTION, "Update migration plan", "Tap to review the details")
                }

                MigrationAttentionKind.TRANSFER_EXPIRED -> {
                    val range = data.attentionRangeText
                    BannerCopy(
                        phase = MigrationBannerPhase.ATTENTION,
                        title = if (range != null) "Transfer $range expired" else "A transfer expired",
                        subtitle = "Tap to review the details",
                    )
                }

                null -> {
                    when {
                        data.isInterruptedByNetworkUpgrade -> {
                            BannerCopy(
                                phase = MigrationBannerPhase.ATTENTION,
                                title = stringRes(DesignR.string.migrationHome_upgradeStoppedTitle).getString(context),
                                subtitle =
                                    stringRes(DesignR.string.migrationHome_upgradeStoppedSubtitle).getString(context),
                            )
                        }

                        // MOB-1750: a small leftover Orchard balance not tied to an unseen in-app
                        // migration celebration gets its own "X ZEC left in Orchard" copy instead of
                        // the "Migration complete" celebration title.
                        data.isComplete && data.isResidueOnly -> {
                            val amount = stringRes(Zatoshi(data.residualBalanceZatoshi)).getString(context)
                            BannerCopy(
                                phase = MigrationBannerPhase.COMPLETE,
                                title = stringRes(DesignR.string.migrationHome_residueTitle, amount).getString(context),
                                subtitle = stringRes(DesignR.string.migrationHome_residueSubtitle).getString(context),
                            )
                        }

                        data.isComplete -> {
                            BannerCopy(MigrationBannerPhase.COMPLETE, null, "Tap to review the details")
                        }

                        // Spec §6.4: numbered per the due transfer, matching the convention used
                        // elsewhere (e.g. Progress's "Transfer ${completedCount + 1}").
                        data.isReadyToSend -> {
                            BannerCopy(
                                phase = MigrationBannerPhase.READY_TO_SEND,
                                title = null,
                                subtitle = "Transfer ${data.completedCount + 1} is ready to send",
                            )
                        }

                        !data.isRunActive -> {
                            BannerCopy(MigrationBannerPhase.REQUIRED, null, null)
                        }

                        // MOB-1620: always the numeric count, including the 0-of-N case right
                        // after the first transfer starts sending — the earlier "First transfer
                        // sending…" copy read as vaguer/stuck to Harry, and 0-based counts render
                        // fine ("0 of 5 transfers done ~0% complete").
                        else -> {
                            BannerCopy(
                                phase = MigrationBannerPhase.IN_PROGRESS,
                                title = null,
                                subtitle =
                                    "${data.completedCount} of ${data.totalCount} transfers done" +
                                        " ~ $percent% complete",
                            )
                        }
                    }
                }
            }
        return MigrationMessageState(
            phase = bannerCopy.phase,
            title = bannerCopy.title,
            progressLabel = bannerCopy.subtitle,
            progressPercent = percent.toFloat(),
            onClick = { openOrchardEntry(data) },
            onButtonClick = { openOrchardEntry(data) },
        )
    }

    /** A tap on a start offer that went stale must not start an Orchard migration that Sapling now ranks above. */
    private fun openOrchardEntry(data: MigrationHomeMessageData) {
        // An active run can read like a new start (split pending), and must stay reachable.
        val isMidRun = latestBanner.isMidRun(accountDataSource.selectedAccountNow())
        if (data.isNewOrchardStart() && !isMidRun && isSaplingAheadOfOrchardStart()) return
        navigationRouter.forward(migrationEntryOf(data))
    }

    private fun isSaplingAheadOfOrchardStart(): Boolean {
        val claim =
            accountDataSource.selectedAccountNow()?.saplingClaim(walletSnapshotDataSource.isFullySyncedNow())
                ?: return false
        return claim.mayHaveFunds && !isRuledOut(claim) && !saplingMigrationGuard.isSteppedAside(claim)
    }

    /** The Sapling offer: Sapling-only copy, opening the Sapling setup screen for the account it was decided on. */
    private fun createSaplingMessageState(data: SaplingMigrationHomeMessageData): HomeMessageState {
        // Re-checked at tap time; the setup screen then runs the full guard.
        val onOpen: () -> Unit = {
            val account =
                accountDataSource
                    .selectedAccountNow()
                    ?.takeIf { it.sdkAccount.accountUuid.toStorageKeyId() == data.accountKeyId }
            val available = (account as? ZodlAccount)?.saplingBalance?.available?.value ?: 0L
            // The latest offer is gone once a run, a pending migration or a step-aside rules the move out.
            val isStillOffered = data.isActionable && latestBanner?.sapling?.accountKeyId == data.accountKeyId
            if (isStillOffered &&
                walletSnapshotDataSource.isFullySyncedNow() &&
                available >= SAPLING_MIGRATION_MIN_ZATOSHI
            ) {
                navigationRouter.forward(SaplingMigrationSetupArgs(data.accountKeyId))
            }
        }
        return MigrationMessageState(
            phase = MigrationBannerPhase.REQUIRED,
            title = stringRes(DesignR.string.saplingMigrationHome_title).getString(context),
            progressLabel = stringRes(DesignR.string.saplingMigrationHome_subtitle).getString(context),
            onClick = onOpen.takeIf { data.isActionable },
            onButtonClick = onOpen,
            isButtonEnabled = data.isActionable,
        )
    }

    /** The Sapling leftover: Sapling-only copy, opening the lock screen for the account it was decided on. */
    private fun createSaplingLeftoverMessageState(data: SaplingLeftoverHomeMessageData): HomeMessageState {
        val onOpen: () -> Unit = {
            val isStillShown =
                data.isActionable && latestBanner?.saplingLeftover?.accountKeyId == data.accountKeyId
            if (isStillShown &&
                walletSnapshotDataSource.isFullySyncedNow() &&
                accountDataSource.selectedAccountNow().hasSaplingLeftover(data.accountKeyId)
            ) {
                navigationRouter.forward(SaplingLeftoverArgs(data.accountKeyId))
            }
        }
        return MigrationMessageState(
            phase = MigrationBannerPhase.COMPLETE,
            title =
                stringRes(DesignR.string.saplingLeftoverHome_title, stringRes(Zatoshi(data.availableZatoshi)))
                    .getString(context),
            progressLabel = stringRes(DesignR.string.migrationHome_residueSubtitle).getString(context),
            onClick = onOpen.takeIf { data.isActionable },
            onButtonClick = onOpen,
            isButtonEnabled = data.isActionable,
        )
    }

    // Spec §6.2/§6.3 home-banner support — the affected transfers correlate by stable engine id
    // ON the live snapshot (display index and engine id live on the same row now).
    private fun attentionInfoFor(
        reason: AttentionReason,
        snapshot: LiveMigrationSnapshot?,
    ): Pair<MigrationAttentionKind, String?> {
        val kind = reason.toUiKind()
        if (snapshot == null) return kind to null
        val rangeText =
            reason
                .affectedTransferIndices(snapshot, Clock.System.now())
                .toMigrationRangeText()
        return kind to rangeText
    }
}

/**
 * Where an entry into the Orchard migration lands for the banner payload [data]: the Home banner and the Move to
 * Ironwood button of the PQ Edit Amount drawer both route through it, so a wallet mid-migration lands on its progress
 * from either. No payload (no banner to show) starts the migration at its setup screen.
 *
 * A plan needing re-confirmation (spec §6.2/§6.3) always routes to the Transfer Invalid info screen, regardless of its
 * last-known progress/completion state. A complete one opens the celebration screen, whose MigrationCompleteVM.onDone()
 * owns the seen-flag decision; MOB-1750: isResidueOnly threads which copy/summary variant MigrationCompleteScreen
 * renders. Ready-to-send routes to Progress too: everything is pre-signed, so there is nothing to review, and
 * Progress's foreground broadcast loop executes the step silently while the user watches (TransferReview screen
 * deleted 2026-07-30).
 */
internal fun migrationEntryOf(data: MigrationHomeMessageData?): Any =
    when {
        data == null -> MigrationSetupArgs
        data.attentionKind != null -> MigrationTransferInvalidArgs
        data.isComplete -> MigrationCompleteArgs(isResidueOnly = data.isResidueOnly)
        data.isReadyToSend || data.isRunActive -> MigrationProgressArgs
        else -> MigrationSetupArgs
    }

/**
 * A balance read mid-sync may be transient, so only a synced one may release a step-aside; until then any recorded
 * step-aside holds.
 */
private fun SaplingMigrationGuard.isSteppedAside(claim: SaplingClaim): Boolean =
    if (claim.isFullySynced && claim.availableZatoshi != null) {
        isSteppedAside(claim.accountKeyId, claim.availableZatoshi)
    } else {
        claim.accountKeyId in steppedAsideBalances.value
    }

private fun AccountDataSource.selectedAccountNow(): WalletAccount? = allAccounts.value?.firstOrNull { it.isSelected }

private fun WalletSnapshotDataSource.isFullySyncedNow(): Boolean =
    observe().value?.status == Synchronizer.Status.SYNCED

private fun Banner?.isMidRun(account: WalletAccount?): Boolean {
    val accountKeyId = account?.sdkAccount?.accountUuid?.toStorageKeyId() ?: return false
    return this?.activeRunAccountKeyId == accountKeyId
}

/** Whether [this] offers to start a new Orchard migration, as opposed to reaching one the engine already holds. */
private fun MigrationHomeMessageData.isNewOrchardStart(): Boolean = isOrchardOfferOrNone() && totalCount == 0

/** Null for an account that is not a software one: its Sapling funds are never acted on. */
private fun WalletAccount.saplingClaim(isFullySynced: Boolean): SaplingClaim? =
    (this as? ZodlAccount)?.let {
        SaplingClaim(
            accountKeyId = sdkAccount.accountUuid.toStorageKeyId(),
            availableZatoshi = saplingBalance?.available?.value,
            totalZatoshi = saplingBalance?.total?.value,
            isFullySynced = isFullySynced,
            mayHaveFunds = mayHaveSaplingFunds(isFullySynced),
            isUnconfirmedLeftover = !isFullySynced && hasUnconfirmedSaplingLeftover(),
        )
    }

/**
 * Whether a software account's Sapling funds are, or may turn out to be, an amount to move or a leftover. An unloaded
 * balance may, the Ironwood one a leftover depends on included. While not synced, pending funds count as available, as
 * scanning can hold spendable notes back as pending.
 */
private fun ZodlAccount.mayHaveSaplingFunds(isFullySynced: Boolean): Boolean {
    val sapling = saplingBalance ?: return true
    val spendable =
        if (isFullySynced) {
            sapling
        } else {
            sapling.copy(available = sapling.total, changePending = Zatoshi(0L), valuePending = Zatoshi(0L))
        }
    return when (saplingBalanceIneligibility(spendable, ironwoodBalance, SaplingMigrationPurpose.MOVABLE)) {
        null, SaplingMigrationIneligibility.BALANCE_UNKNOWN -> true
        else -> false
    }
}

/** Whether the Sapling balance is below what the move is offered for and not, as it stands, a leftover. */
private fun ZodlAccount.hasUnconfirmedSaplingLeftover(): Boolean {
    val sapling = saplingBalance ?: return false
    return sapling.total.value < SAPLING_MIGRATION_MIN_ZATOSHI &&
        saplingBalanceIneligibility(sapling, ironwoodBalance, SaplingMigrationPurpose.LEFTOVER) != null
}

private fun WalletAccount?.hasSaplingLeftover(accountKeyId: String): Boolean {
    val sapling = (this as? ZodlAccount)?.saplingBalance ?: return false
    return sdkAccount.accountUuid.toStorageKeyId() == accountKeyId &&
        saplingBalanceIneligibility(sapling, ironwoodBalance, SaplingMigrationPurpose.LEFTOVER) == null
}

/**
 * The Sapling offer for the Home banner, ahead of the Orchard offers ("Migrate now", residue) but behind every other
 * Orchard message; null unless [saplingMigrationIneligibility] finds [account] eligible. Step-asides are applied
 * separately, against the guard's live map.
 */
@Suppress("LongParameterList")
internal fun saplingMigrationMessageFor(
    account: WalletAccount?,
    accountKeyId: String,
    isFullySynced: Boolean,
    isMigrationStateKnown: Boolean,
    migrationState: MigrationState?,
    orchardBalanceZatoshi: Long?,
    orchardMessage: MigrationHomeMessageData?,
): SaplingMigrationHomeMessageData? =
    saplingZatoshiFor(
        purpose = SaplingMigrationPurpose.OFFER,
        account = account,
        accountKeyId = accountKeyId,
        isFullySynced = isFullySynced,
        isMigrationStateKnown = isMigrationStateKnown,
        migrationState = migrationState,
        orchardBalanceZatoshi = orchardBalanceZatoshi,
        orchardMessage = orchardMessage,
    )?.let { SaplingMigrationHomeMessageData(accountKeyId = accountKeyId, availableZatoshi = it) }

/**
 * The Sapling leftover for the Home banner: like [saplingMigrationMessageFor], for a balance too small to be offered
 * the move, so never both.
 */
@Suppress("LongParameterList")
internal fun saplingLeftoverMessageFor(
    account: WalletAccount?,
    accountKeyId: String,
    isFullySynced: Boolean,
    isMigrationStateKnown: Boolean,
    migrationState: MigrationState?,
    orchardBalanceZatoshi: Long?,
    orchardMessage: MigrationHomeMessageData?,
): SaplingLeftoverHomeMessageData? =
    saplingZatoshiFor(
        purpose = SaplingMigrationPurpose.LEFTOVER,
        account = account,
        accountKeyId = accountKeyId,
        isFullySynced = isFullySynced,
        isMigrationStateKnown = isMigrationStateKnown,
        migrationState = migrationState,
        orchardBalanceZatoshi = orchardBalanceZatoshi,
        orchardMessage = orchardMessage,
    )?.let { SaplingLeftoverHomeMessageData(accountKeyId = accountKeyId, availableZatoshi = it) }

/** The AVAILABLE Sapling balance Home may name for [purpose], null when there is none. */
@Suppress("LongParameterList")
private fun saplingZatoshiFor(
    purpose: SaplingMigrationPurpose,
    account: WalletAccount?,
    accountKeyId: String,
    isFullySynced: Boolean,
    isMigrationStateKnown: Boolean,
    migrationState: MigrationState?,
    orchardBalanceZatoshi: Long?,
    orchardMessage: MigrationHomeMessageData?,
): Long? {
    val ineligibility =
        saplingMigrationIneligibility(
            account = account,
            accountKeyId = accountKeyId,
            isFullySynced = isFullySynced,
            isMigrationStateKnown = isMigrationStateKnown,
            migrationState = migrationState,
            orchardBalanceZatoshi = orchardBalanceZatoshi,
            orchardMessage = orchardMessage,
            steppedAsideAtBalanceZatoshi = null,
            purpose = purpose,
        )
    val available = account?.saplingBalance?.available
    return available?.value.takeIf { ineligibility == null }
}

/**
 * The migration home-banner decision — a pure function over LIVE inputs only (engine state,
 * engine-derived snapshot, live balance, UX seen-flag). The old plan-cache inputs are gone; every
 * branch maps onto the live-conditions table in
 * `spec/2026-07-30-plan-cache-elimination-proposal.md` §3:
 *
 * - round running                → engine InProgress (counts from [snapshot])
 * - celebration (campaign done)  → engine Complete && balance < RESIDUAL_MIN && !hasSeenComplete
 * - residue (lock/migrate-anyway)→ migratable total > dust threshold && balance < RESIDUAL_MIN &&
 *                                   not running
 * - next round / never migrated  → balance ≥ RESIDUAL_MIN && not running → "Migrate now"
 *
 * The "Complete && balance ≥ min ⇒ Migrate now" mapping is deliberately identical whether the
 * balance is a next Keystone round's residual or newly received funds — both need a migration, so
 * the ambiguity the old cleared-plan marker guarded against does not exist.
 *
 * The residue branch's lower bound is gated on [migratableOrchardTotalZatoshi] — Kris
 * Nuttycombe's per-note total (sum of each spendable note's value net of MARGINAL_FEE, over notes
 * whose value exceeds MARGINAL_FEE), not the raw [orchardBalanceZatoshi] — a raw balance can sit
 * above [dustThresholdZatoshi] while being made up entirely of notes too small individually to be
 * worth spending. The displayed amount ([MigrationHomeMessageData.residualBalanceZatoshi]) still
 * uses the raw balance — the user's real, current Orchard balance — only the "is this worth
 * prompting about" gate uses the net-of-fee total.
 *
 * The residue branch is additionally gated on [isFullySynced]: [orchardBalanceZatoshi] and
 * [migratableOrchardTotalZatoshi] are two independent reads of the same, still-changing DB while
 * the wallet is mid-sync, and can disagree window-to-window — firing the residue prompt on that
 * stale pair produced a bogus balance and a "Migrate anyway" that failed with "no Orchard input
 * found" once the notes it referenced had moved on. Not applied to the other branches above: the
 * celebration branch is explicitly out of scope for this fix, and the plain "Migrate now" branch
 * only shows a CTA (no one-click transfer proposal) so the same race isn't user-visible there.
 *
 * [orchardBalanceZatoshi] is null while the balance snapshot has not loaded yet — never coerced to
 * zero, which would misreport an unknown balance as "nothing left". The three balance-dependent
 * branches (celebration, residue, plain "Migrate now") each require it non-null and fall through to
 * `null` (no banner) otherwise; the RequiresAttention and InProgress branches above them don't read
 * the balance at all, so a null balance never suppresses those.
 *
 * The one-time notice that the NU7 upgrade stopped a run (and the SDK cancelled it) comes first, ahead of the
 * attention branch: the cancelled run stays persisted as failed, so that branch would otherwise hide the notice
 * behind "Update migration plan". A new run in progress still wins.
 */
@Suppress("CyclomaticComplexMethod")
internal fun migrationMessageFor(
    sdkState: MigrationState?,
    snapshot: LiveMigrationSnapshot?,
    hasSeenComplete: Boolean,
    orchardBalanceZatoshi: Long?,
    migratableOrchardTotalZatoshi: Long = orchardBalanceZatoshi ?: 0L,
    dustThresholdZatoshi: Long = MIGRATION_DUST_THRESHOLD_ZATOSHI,
    isFullySynced: Boolean = true,
    isBackgroundExecutionAvailable: Boolean = true,
    hasOverdueTransfers: Boolean = false,
    now: Instant = Clock.System.now(),
    attentionKind: MigrationAttentionKind? = null,
    attentionRangeText: String? = null,
    isUpgradeNoticePending: Boolean = false,
): MigrationHomeMessageData? {
    val next = snapshot?.nextPending
    // A RequiresAttention state WITH live run statuses is still a mid-run condition (e.g. the
    // transient SyncRequiredBeforeNext) — the balance-driven residue/required branches below must
    // not fire over it (the old plan-cache equivalent was their `plan == null` guard). With no
    // statuses (defensive: attention without a run) they stay reachable.
    val midRunAttention = sdkState is MigrationState.RequiresAttention && snapshot != null
    // A committed schedule that never received its external (Keystone) signature can NEVER
    // self-resolve — unlike SCHEDULE/ANCHOR_BOUNDARY/DEPENDENCIES, which clear as blocks mine,
    // SIGNATURE only clears when a human hands the device a QR to sign. There is no "wait longer"
    // that helps here, so its presence alone (no time threshold) is treated as "this plan needs
    // attention" and routed through the exact same flow a brand-new migration uses
    // (isRunActive = false below) rather than the passive "in progress" Progress screen, which has
    // no way to re-trigger signing. This is safe to re-enter: the engine's own commit_or_reuse
    // (zcash_pool_migration engine.rs) returns the SAME already-committed, still-unsigned PCZTs
    // from persisted state whenever a live (non-terminal) migration already exists for the
    // account — it does not attempt a second, conflicting commit. Found live 2026-08-02: a JNI
    // linkage bug (since fixed) could crash the app between commit and the first QR display,
    // leaving a schedule permanently stuck exactly like this.
    val hasSignatureBlock =
        snapshot?.let { s ->
            s.transfers.any { it.blocker == MigrationTransferBlocker.SIGNATURE } ||
                s.preparations.any { it.blocker == MigrationTransferBlocker.SIGNATURE }
        } ?: false
    return when {
        isUpgradeNoticePending && sdkState !is MigrationState.InProgress -> {
            MigrationHomeMessageData(isRunActive = false, isInterruptedByNetworkUpgrade = true)
        }

        // Spec §6.2/§6.3 — takes priority over InProgress/Complete below.
        // SyncRequiredBeforeNext is explicitly excluded (a transient "keep syncing" condition,
        // not a user-action-required expiry) — falls through to the ordinary branches.
        sdkState is MigrationState.RequiresAttention &&
            sdkState.reason != AttentionReason.SyncRequiredBeforeNext &&
            snapshot != null -> {
            MigrationHomeMessageData(
                isRunActive = true,
                completedCount = snapshot.completedCount,
                totalCount = snapshot.totalCount,
                attentionKind = attentionKind ?: sdkState.reason.toUiKind(),
                attentionRangeText = attentionRangeText,
            )
        }

        sdkState is MigrationState.InProgress &&
            !hasSignatureBlock &&
            next != null &&
            !isBackgroundExecutionAvailable &&
            !hasOverdueTransfers &&
            next.scheduledAt <= now -> {
            MigrationHomeMessageData(
                isRunActive = true,
                completedCount = snapshot.completedCount,
                totalCount = snapshot.totalCount,
                isReadyToSend = true,
            )
        }

        sdkState is MigrationState.InProgress -> {
            MigrationHomeMessageData(
                isRunActive = !hasSignatureBlock,
                completedCount = snapshot?.completedCount ?: 0,
                totalCount = snapshot?.totalCount ?: 0,
            )
        }

        // Celebration: the campaign is genuinely done (nothing migratable left) and the user
        // hasn't engaged with the completion screen yet. Stays visible until MigrationCompleteVM
        // .onDone() marks it seen.
        sdkState == MigrationState.Complete &&
            !hasSeenComplete &&
            orchardBalanceZatoshi != null &&
            orchardBalanceZatoshi < MIGRATION_RESIDUAL_MIN_ZATOSHI -> {
            MigrationHomeMessageData(
                isRunActive = false,
                completedCount = snapshot?.completedCount ?: 0,
                totalCount = snapshot?.totalCount ?: 0,
                isComplete = true,
            )
        }

        // RESIDUE: a leftover Orchard balance above dust but below the migratable minimum. The
        // engine cannot migrate it (proposeMigrationTransfers → NothingToMigrate), so present it
        // as "migration completed" and route to MigrationCompleteScreen, whose residue flow lets
        // the user LOCK it or MIGRATE it anyway. The reported balance is the *spendable* Orchard
        // balance (locked notes excluded), so locking makes this stop firing on its own.
        // Lower bound uses migratableOrchardTotalZatoshi (per-note, net of MARGINAL_FEE), not the
        // raw balance — see the function doc. Gated on isFullySynced: orchardBalanceZatoshi (live
        // synchronizer balance) and migratableOrchardTotalZatoshi (one-shot SQLite query) can
        // disagree with each other while the wallet is still catching up to the chain tip — both
        // read the same DB but at different consistency points during active scanning. Firing this
        // branch on stale/mid-sync data showed a bogus "X ZEC left in Orchard" popup and let
        // "Migrate anyway" propose a transfer against notes that no longer existed by the time the
        // proposal ran (Slack repro, 2026-08-24).
        !midRunAttention &&
            isFullySynced &&
            orchardBalanceZatoshi != null &&
            migratableOrchardTotalZatoshi > dustThresholdZatoshi &&
            orchardBalanceZatoshi < MIGRATION_RESIDUAL_MIN_ZATOSHI -> {
            MigrationHomeMessageData(
                isRunActive = false,
                isComplete = true,
                isResidueOnly = true,
                residualBalanceZatoshi = orchardBalanceZatoshi,
            )
        }

        // Migratable balance with no run in progress — covers "never migrated", "a Keystone round
        // finished, residual needs another round" (engine still reports Complete), and "campaign
        // done but new funds arrived". All three correctly say "Migrate now".
        !midRunAttention &&
            orchardBalanceZatoshi != null &&
            orchardBalanceZatoshi >= MIGRATION_RESIDUAL_MIN_ZATOSHI -> {
            MigrationHomeMessageData(isRunActive = false)
        }

        else -> {
            null
        }
    }
}
