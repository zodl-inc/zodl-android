package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.MessageAvailabilityDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.migration.MigrationHomeMessageSource
import co.electriccoin.zcash.ui.common.model.SynchronizerError
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.provider.CrashReportingStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.repository.HomeMessageCacheRepository
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.RuntimeMessage
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatusRepository
import co.electriccoin.zcash.ui.common.repository.WalletStatusMessage
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.voting.VotingHomeMessageSource
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.seconds

class GetHomeMessageUseCase(
    private val walletBackupMessageUseCase: WalletBackupMessageUseCase,
    private val crashReportingStorageProvider: CrashReportingStorageProvider,
    private val walletSnapshotDataSource: WalletSnapshotDataSource,
    private val getIsShieldReady: GetIsShieldReadyUseCase,
    private val exchangeRateRepository: ExchangeRateRepository,
    private val accountDataSource: AccountDataSource,
    private val messageAvailabilityDataSource: MessageAvailabilityDataSource,
    private val cache: HomeMessageCacheRepository,
    private val migrationHomeMessageSource: MigrationHomeMessageSource,
    private val votingHomeMessageSource: VotingHomeMessageSource,
    private val observeOhttpOptInVisible: ObserveOhttpOptInVisibleUseCase,
    private val walletConnectionStatusRepository: WalletConnectionStatusRepository,
    private val tpqMigrationEntry: TPQMigrationEntry,
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
) {
    /** The home message to show. The 1 s debounce smooths status flapping. */
    @OptIn(FlowPreview::class)
    fun observe(): Flow<HomeMessageData?> =
        combine(
            observeRuntimeMessage(),
            walletBackupMessageUseCase.observe(),
            observeIsTorMessageVisible(),
            observeIsExchangeRateMessageVisible(),
            combine(
                votingHomeMessageSource.observeIsCoinholderPollingMessageVisible(),
                crashReportingStorageProvider.observe().map { it == null },
                observeOhttpOptInVisible(),
                observeIsTPQPromptVisible(),
            ) { isCoinholderPollingVisible, isCrashReportingVisible, isOhttpOptInVisible, isTPQVisible ->
                TrailingPrioritizedInputs(
                    isCoinholderPollingVisible,
                    isCrashReportingVisible,
                    isOhttpOptInVisible,
                    isTPQVisible,
                )
            },
        ) { runtime, backup, isTorAvailable, isCCAvailable, trailing ->
            HomeMessageCandidate(
                message =
                    createHomeMessage(
                        runtimeMessage = runtime.message,
                        backup = backup,
                        isTorVisible = isTorAvailable,
                        isCurrencyConversionEnabled = isCCAvailable,
                        isCoinholderPollingVisible = trailing.isCoinholderPollingVisible,
                        isCrashReportingVisible = trailing.isCrashReportingVisible,
                        isOhttpOptInVisible = trailing.isOhttpOptInVisible,
                        isTPQMigrationVisible = trailing.isTPQMigrationVisible,
                        isWalletReady = runtime.isWalletReady,
                    ),
                isWalletReady = runtime.isWalletReady,
            )
        }.distinctUntilChanged()
            .debounce(1.seconds)
            .distinctUntilChanged()
            .map { candidate -> prioritizeMessage(candidate) }

    /** The PQ prompt also waits for a full sync (MOB-2974): while the wallet is catching up, funds may be missing. */
    private fun observeIsTPQPromptVisible(): Flow<Boolean> =
        combine(
            tpqMigrationEntry.observeIsHomePromptVisible(),
            walletSnapshotDataSource
                .observe()
                .map { it?.status == Synchronizer.Status.SYNCED }
                .distinctUntilChanged()
        ) { isPromptVisible, isSynced -> isPromptVisible && isSynced }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeShieldFundsMessage() =
        accountDataSource.selectedAccount.flatMapLatest { account ->
            val shieldableBalance = account?.shieldableTransparentBalance
            when {
                account == null || shieldableBalance == null -> {
                    flowOf(null)
                }

                isShieldFundsMessageEligible(account) -> {
                    combine(
                        messageAvailabilityDataSource.canShowShieldMessage,
                        getIsShieldReady.observe(),
                    ) { canShowShieldMessage, isShieldReady ->
                        when {
                            !canShowShieldMessage -> null
                            else -> HomeMessageData.ShieldFunds(shieldableBalance, isShieldEnabled = isShieldReady)
                        }
                    }
                }

                else -> {
                    flowOf(null)
                }
            }
        }

    /** The message to show before the hysteresis, and [RuntimeMessageInputs.isWalletReady]. */
    private data class HomeMessageCandidate(
        val message: HomeMessageData?,
        val isWalletReady: Boolean,
    )

    /** The [RuntimeMessage] to show, and whether the messages below the wallet's own status may show at all. */
    private data class RuntimeMessageInputs(
        val message: RuntimeMessage?,
        val isWalletReady: Boolean,
    )

    /**
     * [HomeMessageData.CoinholderPolling], [HomeMessageData.CrashReport] and [HomeMessageData.OhttpOptIn] bundled into
     * one flow purely so the outer `observe()` combine (already at kotlinx's 5-flow overload
     * ceiling) doesn't need a 6th argument.
     */
    private data class TrailingPrioritizedInputs(
        val isCoinholderPollingVisible: Boolean,
        val isCrashReportingVisible: Boolean,
        val isOhttpOptInVisible: Boolean,
        val isTPQMigrationVisible: Boolean,
    )

    /**
     * The connection, error or sync message of [walletStatusMessageFor]; the migration and shield funds messages wait
     * until the wallet is ready, as a user can't act on them while it is disconnected, erroring or syncing.
     */
    private fun observeRuntimeMessage(): Flow<RuntimeMessageInputs> =
        combine(
            observeWalletStatus(),
            migrationHomeMessageSource.observe(),
            observeShieldFundsMessage(),
        ) { status, migration, shieldFunds ->
            status.copy(message = status.message ?: (migration ?: shieldFunds).takeIf { status.isWalletReady })
        }

    private fun observeWalletStatus(): Flow<RuntimeMessageInputs> =
        combine(
            walletConnectionStatusRepository.status,
            walletSnapshotDataSource.observe(),
            accountDataSource.selectedAccount,
            isTorEnabledStorageProvider.observe(),
        ) { connection, snapshot, account, isTorEnabled ->
            RuntimeMessageInputs(
                message =
                    walletStatusMessageFor(
                        connection = connection,
                        snapshot = snapshot,
                        someBalance = (account?.spendableShieldedBalance?.value ?: 0) > 0,
                        isTorEnabled = isTorEnabled == true,
                    ),
                isWalletReady = connection.isWalletReady,
            )
        }.distinctUntilChanged()

    private fun observeIsExchangeRateMessageVisible() =
        exchangeRateRepository.state
            .map { it == ExchangeRateState.OptIn }
            .distinctUntilChanged()

    /**
     * The Tor opt-in no longer shows on Home (MOB-2989): users run into connection problems with Tor, and OHTTP covers
     * most of what it was for. Tor stays in Settings, and users who turned it on keep it on.
     */
    private fun observeIsTorMessageVisible() = flowOf(false)

    /**
     * Applies the hysteresis of [prioritizeHomeMessage] and remembers what was shown. The wallet's connection and sync
     * status, and the gap while one of its delays runs, leave that memory untouched: a launch that shows Connecting
     * must not suppress the opt-in messages, and one that was on screen returns after an interruption.
     */
    private fun prioritizeMessage(candidate: HomeMessageCandidate): HomeMessageData? {
        val message = candidate.message
        if (message is WalletStatusMessage || (message == null && !candidate.isWalletReady)) {
            Twig.debug { "Home message: wallet status ${message?.let { it::class.simpleName }}" }
            return message
        }

        val result =
            prioritizeHomeMessage(
                message = message,
                lastMessage = cache.lastMessage,
                lastShownMessage = cache.lastShownMessage,
            )

        if (result != null) {
            messageAvailabilityDataSource.onMessageShown()
            cache.lastShownMessage = result
        }
        cache.lastMessage = result

        Twig.debug {
            when {
                message == null -> "Home message: no message to show"
                result == null -> "Home message: ${message::class.simpleName} was filtered out"
                else -> "Home message: ${result::class.simpleName} shown"
            }
        }

        return result
    }
}

/**
 * Resolves the single [HomeMessageData] to show, applying the MOB-1787 rule that an urgent
 * [HomeMessageData.Backup] (i.e. [backup] is [WalletBackupData.Available] — seed not backed up
 * and a balance has been received, as already gated by `WalletBackupMessageUseCase`, snooze
 * included) outranks everything except the wallet's own status (MOB-2338): the migration and shield funds messages as
 * well as the other [co.electriccoin.zcash.ui.common.repository.Prioritized] messages.
 *
 * The wallet's status ([isWalletStatus]) goes first. While the wallet is connecting or syncing ([isWalletReady] false)
 * and has no status message yet, nothing shows, a due backup included. After the backup come the rest of
 * [runtimeMessage] and the opt-in messages in their existing order.
 *
 * The Quantum Safe prompt ranks last, as on iOS: every status message, the backup reminder, shield funds, the Orchard
 * migration banner and every opt-in message goes first.
 */
internal fun createHomeMessage(
    runtimeMessage: RuntimeMessage?,
    backup: WalletBackupData,
    isTorVisible: Boolean,
    isCurrencyConversionEnabled: Boolean,
    isCoinholderPollingVisible: Boolean,
    isCrashReportingVisible: Boolean,
    isOhttpOptInVisible: Boolean = false,
    isTPQMigrationVisible: Boolean = false,
    isWalletReady: Boolean = true,
): HomeMessageData? =
    when {
        runtimeMessage?.isWalletStatus == true -> runtimeMessage
        !isWalletReady -> null
        backup is WalletBackupData.Available -> HomeMessageData.Backup
        runtimeMessage != null -> runtimeMessage
        isCoinholderPollingVisible -> HomeMessageData.CoinholderPolling
        isTorVisible -> HomeMessageData.EnableTor
        isCurrencyConversionEnabled -> HomeMessageData.EnableCurrencyConversion
        isCrashReportingVisible -> HomeMessageData.CrashReport
        isOhttpOptInVisible -> HomeMessageData.OhttpOptIn
        isTPQMigrationVisible -> HomeMessageData.TPQMigration
        else -> null
    }

/**
 * Whether the message says how the wallet itself is doing, an error included, and so goes before a due backup. This is
 * more than [WalletStatusMessage], which is about not counting as a shown message: an error does count.
 */
private val RuntimeMessage.isWalletStatus: Boolean
    get() =
        when (this) {
            is WalletStatusMessage, is HomeMessageData.Error, HomeMessageData.Updating -> true
            is MigrationHomeMessage, is HomeMessageData.ShieldFunds -> false
        }

/**
 * Pure decision function behind [GetHomeMessageUseCase]'s `prioritizeMessage` — extracted (like
 * [createHomeMessage] and [syncingMessageFor]) so its logic is directly unit-testable without
 * standing up the whole use case's dependency graph.
 *
 * MOB-1787: [message] being [RuntimeMessage] or an urgent [HomeMessageData.Backup] (only ever
 * produced by [createHomeMessage] when the seed is unbacked, a balance has been received and the
 * wallet's own status has nothing to say) must always show immediately, bypassing the hysteresis
 * below. That hysteresis exists to avoid flicker for optional/dismissible
 * [co.electriccoin.zcash.ui.common.repository.Prioritized] messages — without the
 * [HomeMessageData.Backup] special-case here, a previously-shown [RuntimeMessage]
 * (priority `Int.MAX_VALUE`), e.g. an error, cached as [lastShownMessage] would make Backup's
 * finite priority (6) look "lower" and get silently filtered out by [isHigherPriorityMessage] below.
 *
 * The Quantum Safe prompt bypasses the hysteresis too: a sync message shown before it must not hide it.
 */
internal fun prioritizeHomeMessage(
    message: HomeMessageData?,
    lastMessage: HomeMessageData?,
    lastShownMessage: HomeMessageData?,
): HomeMessageData? {
    val isSameMessageUpdate = message?.priority == lastMessage?.priority
    val someMessageBeenShownInForeground = lastShownMessage != null
    val hasNoMessageBeenShownLately = lastMessage == null
    val isHigherPriorityMessage = (message?.priority ?: 0) > (lastShownMessage?.priority ?: 0)
    return when {
        message == null -> {
            null
        }

        message is RuntimeMessage || message is HomeMessageData.Backup || message is HomeMessageData.TPQMigration -> {
            message
        }

        isSameMessageUpdate -> {
            message
        }

        isHigherPriorityMessage -> {
            if (hasNoMessageBeenShownLately) {
                if (someMessageBeenShownInForeground) null else message
            } else {
                message
            }
        }

        else -> {
            null
        }
    }
}

/**
 * Whether the messages below the wallet's own status may show: the wallet is up to date, or catching up briefly after
 * having been so.
 */
private val WalletConnectionStatus.isWalletReady: Boolean
    get() = this == WalletConnectionStatus.UpToDate || this == WalletConnectionStatus.CatchingUp

/**
 * The message for the wallet's connection and sync, in this order: [HomeMessageData.Disconnected], a synchronizer
 * [HomeMessageData.Error], [HomeMessageData.Connecting] or [HomeMessageData.Reconnecting], then the sync progress.
 * Null when there is none: a delay is still running, or the wallet is ready.
 */
internal fun walletStatusMessageFor(
    connection: WalletConnectionStatus,
    snapshot: WalletSnapshot?,
    someBalance: Boolean,
    isTorEnabled: Boolean,
): RuntimeMessage? =
    if (connection is WalletConnectionStatus.Problem) {
        HomeMessageData.Disconnected(connection.problem)
    } else {
        snapshot?.let(::synchronizerErrorMessageFor)
            ?: connectionMessageFor(connection, snapshot, someBalance, isTorEnabled)
    }

private fun connectionMessageFor(
    connection: WalletConnectionStatus,
    snapshot: WalletSnapshot?,
    someBalance: Boolean,
    isTorEnabled: Boolean,
): RuntimeMessage? =
    when (connection) {
        is WalletConnectionStatus.Connecting -> {
            HomeMessageData.Connecting(isStillConnecting = connection.isStillConnecting, isOverTor = isTorEnabled)
        }

        WalletConnectionStatus.Reconnecting -> {
            HomeMessageData.Reconnecting
        }

        WalletConnectionStatus.SyncRunning -> {
            snapshot?.let { syncingMessageFor(it, someBalance) }
        }

        else -> {
            null
        }
    }

/** A synchronizer error worth showing; a processor error caused by cancellation is not one. */
private fun synchronizerErrorMessageFor(walletSnapshot: WalletSnapshot): HomeMessageData.Error? {
    val error = walletSnapshot.synchronizerError
    return if (error == null || (error is SynchronizerError.Processor && error.cause is CancellationException)) {
        null
    } else {
        HomeMessageData.Error(error)
    }
}

/**
 * Whether [account] may be offered the shield-funds message: it must be able to spend, since
 * shielding spends its transparent funds, and hold enough of them to be worth shielding.
 */
internal fun isShieldFundsMessageEligible(account: WalletAccount): Boolean =
    account.isSpendable && account.isShieldingAvailable == true

/**
 * The sync progress message of a [Synchronizer.Status.SYNCING] snapshot: [HomeMessageData.Resyncing] or
 * [HomeMessageData.Restoring] by its restoring state, [HomeMessageData.Syncing] otherwise; null for any other status.
 * While restoring, the funds count as spendable only when the SDK says so and [someBalance] is there.
 */
@Suppress("MagicNumber")
internal fun syncingMessageFor(
    walletSnapshot: WalletSnapshot,
    someBalance: Boolean,
): RuntimeMessage? {
    if (walletSnapshot.status != Synchronizer.Status.SYNCING) return null

    val progress = walletSnapshot.progress.decimal * 100f
    return when (walletSnapshot.restoringState) {
        WalletRestoringState.RESYNCING -> HomeMessageData.Resyncing(progress)
        WalletRestoringState.RESTORING -> HomeMessageData.Restoring(walletSnapshot.isSpendable && someBalance, progress)
        else -> HomeMessageData.Syncing(progress = progress)
    }
}
