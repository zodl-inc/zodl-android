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
    private val walletConnectionStatusRepository: WalletConnectionStatusRepository,
    private val exchangeRateRepository: ExchangeRateRepository,
    private val accountDataSource: AccountDataSource,
    private val messageAvailabilityDataSource: MessageAvailabilityDataSource,
    private val cache: HomeMessageCacheRepository,
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val migrationHomeMessageSource: MigrationHomeMessageSource,
    private val votingHomeMessageSource: VotingHomeMessageSource,
    private val observeOhttpOptInVisible: ObserveOhttpOptInVisibleUseCase,
) {
    /**
     * The home message to show. The 1 s debounce smooths status flapping, and it adds about a second to each delay of
     * `WalletStatusTimings.kt`.
     */
    @OptIn(FlowPreview::class)
    fun observe(): Flow<HomeMessageData?> =
        combine(
            observeWalletStatus(),
            observeRuntimeMessageInputs(),
            walletBackupMessageUseCase.observe(),
            observePrioritizedInputs(),
        ) { status, runtime, backup, prioritized ->
            createHomeMessage(
                statusMessage = status.message,
                isUpToDate = status.isUpToDate,
                backup = backup,
                migration = runtime.migration,
                shieldFunds = runtime.shieldFunds,
                isCoinholderPollingVisible = prioritized.isCoinholderPollingVisible,
                isTorVisible = prioritized.isTorVisible,
                isCurrencyConversionEnabled = prioritized.isCurrencyConversionEnabled,
                isCrashReportingVisible = prioritized.isCrashReportingVisible,
                isOhttpOptInVisible = prioritized.isOhttpOptInVisible,
            )
        }.distinctUntilChanged()
            .debounce(1.seconds)
            .distinctUntilChanged()
            .map { message -> prioritizeMessage(message) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeShieldFundsMessage() =
        accountDataSource.selectedAccount.flatMapLatest { account ->
            val transparentBalance = account?.transparentBalance
            when {
                account == null || transparentBalance == null -> {
                    flowOf(null)
                }

                isShieldFundsMessageEligible(account) -> {
                    messageAvailabilityDataSource.canShowShieldMessage
                        .map { canShowShieldMessage ->
                            when {
                                !canShowShieldMessage -> null
                                else -> HomeMessageData.ShieldFunds(transparentBalance)
                            }
                        }
                }

                else -> {
                    flowOf(null)
                }
            }
        }

    /** The connection, error or sync message of [walletStatusMessageFor], and whether the wallet is up to date. */
    private data class WalletStatusInputs(
        val message: RuntimeMessage?,
        val isUpToDate: Boolean,
    )

    /** The messages that wait for an up-to-date wallet, bundled so the `observe()` combine stays within 5 flows. */
    private data class RuntimeMessageInputs(
        val migration: MigrationHomeMessage?,
        val shieldFunds: HomeMessageData.ShieldFunds?,
    )

    /**
     * The visibility of the [co.electriccoin.zcash.ui.common.repository.Prioritized] opt-in messages, bundled so the
     * `observe()` combine stays within kotlinx's 5-flow overload, the same trick as [RuntimeMessageInputs].
     */
    private data class PrioritizedInputs(
        val isCoinholderPollingVisible: Boolean,
        val isTorVisible: Boolean,
        val isCurrencyConversionEnabled: Boolean,
        val isCrashReportingVisible: Boolean,
        val isOhttpOptInVisible: Boolean,
    )

    private fun observeWalletStatus(): Flow<WalletStatusInputs> =
        combine(
            walletConnectionStatusRepository.status,
            walletSnapshotDataSource.observe(),
            accountDataSource.selectedAccount,
            isTorEnabledStorageProvider.observe(),
        ) { connection, snapshot, account, isTorEnabled ->
            WalletStatusInputs(
                message =
                    walletStatusMessageFor(
                        connection = connection,
                        snapshot = snapshot,
                        someBalance = (account?.spendableShieldedBalance?.value ?: 0) > 0,
                        isTorEnabled = isTorEnabled,
                    ),
                isUpToDate = connection == WalletConnectionStatus.UpToDate,
            )
        }

    private fun observeRuntimeMessageInputs(): Flow<RuntimeMessageInputs> =
        combine(
            migrationHomeMessageSource.observe(),
            observeShieldFundsMessage(),
            ::RuntimeMessageInputs
        )

    private fun observePrioritizedInputs(): Flow<PrioritizedInputs> =
        combine(
            votingHomeMessageSource.observeIsCoinholderPollingMessageVisible(),
            observeIsTorMessageVisible(),
            observeIsExchangeRateMessageVisible(),
            crashReportingStorageProvider.observe().map { it == null },
            observeOhttpOptInVisible(),
            ::PrioritizedInputs
        )

    private fun observeIsExchangeRateMessageVisible() =
        exchangeRateRepository.state
            .map { it == ExchangeRateState.OptIn }
            .distinctUntilChanged()

    private fun observeIsTorMessageVisible() =
        isTorEnabledStorageProvider.observe().map { it == null }.distinctUntilChanged()

    private fun prioritizeMessage(message: HomeMessageData?): HomeMessageData? {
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
 * The message for the wallet's connection and sync, in this order: [HomeMessageData.NoInternet] and
 * [HomeMessageData.Disconnected], then a synchronizer [HomeMessageData.Error] (shown at once), then
 * [HomeMessageData.Connecting] (with the Tor wording when [isTorEnabled]) and [HomeMessageData.Reconnecting], then the
 * sync progress ([HomeMessageData.Restoring], [HomeMessageData.Resyncing] or [HomeMessageData.Syncing], by the
 * snapshot's restoring state). Null when there is none: a delay is still running, or the wallet is up to date.
 */
internal fun walletStatusMessageFor(
    connection: WalletConnectionStatus,
    snapshot: WalletSnapshot?,
    someBalance: Boolean,
    isTorEnabled: Boolean?,
): RuntimeMessage? =
    when (connection) {
        WalletConnectionStatus.NoInternet -> {
            HomeMessageData.NoInternet
        }

        WalletConnectionStatus.Disconnected -> {
            HomeMessageData.Disconnected
        }

        else -> {
            snapshot?.let(::synchronizerErrorMessageFor)
                ?: connectionMessageFor(connection, snapshot, someBalance, isTorEnabled)
        }
    }

private fun connectionMessageFor(
    connection: WalletConnectionStatus,
    snapshot: WalletSnapshot?,
    someBalance: Boolean,
    isTorEnabled: Boolean?,
): RuntimeMessage? =
    when (connection) {
        is WalletConnectionStatus.Connecting -> {
            HomeMessageData.Connecting(
                isStillConnecting = connection.isStillConnecting,
                isOverTor = isTorEnabled == true,
            )
        }

        WalletConnectionStatus.Reconnecting -> {
            HomeMessageData.Reconnecting
        }

        WalletConnectionStatus.SyncRunning -> {
            snapshot?.let { syncingMessageFor(it, someBalance) }
        }

        WalletConnectionStatus.Pending,
        WalletConnectionStatus.UpToDate,
        WalletConnectionStatus.NoInternet,
        WalletConnectionStatus.Disconnected -> {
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
 * Resolves the single [HomeMessageData] to show. The wallet's [statusMessage] (see [walletStatusMessageFor]) outranks
 * everything. While the wallet is not up to date ([isUpToDate] false) and there is no status message, a delay is still
 * running, so nothing is shown. Once it is up to date: the urgent [HomeMessageData.Backup] (MOB-1787: [backup] is
 * [WalletBackupData.Available], the seed not backed up and a balance received, as already gated by
 * `WalletBackupMessageUseCase`, snooze included), then [migration], [shieldFunds], and the opt-in messages:
 * Coinholder Polling, Tor, currency conversion, crash reports and the private connection.
 *
 * Since MOB-2338 the urgent Backup ranks below the status message on purpose: the user can act on neither while the
 * wallet is connecting or syncing.
 */
@Suppress("CyclomaticComplexMethod")
internal fun createHomeMessage(
    statusMessage: RuntimeMessage?,
    isUpToDate: Boolean,
    backup: WalletBackupData,
    migration: MigrationHomeMessage?,
    shieldFunds: HomeMessageData.ShieldFunds?,
    isCoinholderPollingVisible: Boolean,
    isTorVisible: Boolean,
    isCurrencyConversionEnabled: Boolean,
    isCrashReportingVisible: Boolean,
    isOhttpOptInVisible: Boolean,
): HomeMessageData? =
    when {
        statusMessage != null -> statusMessage
        !isUpToDate -> null
        backup is WalletBackupData.Available -> HomeMessageData.Backup
        migration != null -> migration
        shieldFunds != null -> shieldFunds
        isCoinholderPollingVisible -> HomeMessageData.CoinholderPolling
        isTorVisible -> HomeMessageData.EnableTor
        isCurrencyConversionEnabled -> HomeMessageData.EnableCurrencyConversion
        isCrashReportingVisible -> HomeMessageData.CrashReport
        isOhttpOptInVisible -> HomeMessageData.OhttpOptIn
        else -> null
    }

/**
 * Pure decision function behind [GetHomeMessageUseCase]'s `prioritizeMessage` — extracted (like
 * [createHomeMessage] and [syncingMessageFor]) so its logic is directly unit-testable without
 * standing up the whole use case's dependency graph.
 *
 * MOB-1787: [message] being [RuntimeMessage] or an urgent [HomeMessageData.Backup] (only ever
 * produced by [createHomeMessage] when the seed is unbacked and a balance has been received, and
 * the wallet is up to date with no status message to show) must always win immediately, bypassing
 * the hysteresis below. That hysteresis exists to avoid flicker for optional/dismissible
 * [co.electriccoin.zcash.ui.common.repository.Prioritized] messages — without the
 * [HomeMessageData.Backup] special-case here, a previously-shown [RuntimeMessage] (priority
 * `Int.MAX_VALUE`, such as the connection or sync message that just cleared) cached as
 * [lastShownMessage] would make Backup's finite priority (6) look "lower" and get silently
 * filtered out by [isHigherPriorityMessage] below.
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

        message is RuntimeMessage || message is HomeMessageData.Backup -> {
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
