package co.electriccoin.zcash.ui.screen.migration.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.awaitUncovered
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LceContent
import co.electriccoin.zcash.ui.common.model.LceState
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.migration.MigrationGateInfo
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.model.mutableLce
import co.electriccoin.zcash.ui.common.model.requireSpendable
import co.electriccoin.zcash.ui.common.model.stateIn
import co.electriccoin.zcash.ui.common.provider.MigrationUpgradeNoticeStorageProvider
import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.usecase.ErrorMapperUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationGateInfoUseCase
import co.electriccoin.zcash.ui.common.usecase.GetMigrationPrivacyOrReviewDestinationUseCase
import co.electriccoin.zcash.ui.common.usecase.GetOrchardBalanceUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationGuard
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibility
import co.electriccoin.zcash.ui.common.usecase.SaplingMigrationIneligibleException
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.stringResByDynamicCurrencyNumber
import co.electriccoin.zcash.ui.ifOnTop
import co.electriccoin.zcash.ui.screen.ExternalUrl
import co.electriccoin.zcash.ui.screen.migration.howitworks.MigrationHowItWorksArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Duration.Companion.seconds
import co.electriccoin.zcash.ui.design.R as DesignR

@Suppress("TooManyFunctions")
class MigrationSetupVM(
    private val getSelectedWalletAccount: GetSelectedWalletAccountUseCase,
    private val getOrchardBalance: GetOrchardBalanceUseCase,
    private val exchangeRateRepository: ExchangeRateRepository,
    private val navigationRouter: NavigationRouter,
    private val errorStateMapper: ErrorMapperUseCase,
    private val getMigrationPrivacyOrReviewDestination: GetMigrationPrivacyOrReviewDestinationUseCase,
    private val getMigrationGateInfo: GetMigrationGateInfoUseCase,
    private val migrationUpgradeNotice: MigrationUpgradeNoticeStorageProvider,
    private val saplingGuard: SaplingMigrationGuard? = null,
    /**
     * Non-null when this screen offers the Sapling→Ironwood move for that account (storage key id) instead of the
     * Orchard one. Only the single immediate transfer is offered then; the scheduled lane stays disabled.
     */
    private val saplingAccountKeyId: String? = null,
    private val walletSnapshotDataSource: WalletSnapshotDataSource? = null,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val isSapling = saplingAccountKeyId != null

    private val accountLce = mutableLce<Zatoshi>()
    private val selectedMode = MutableStateFlow(if (isSapling) MigrationMode.IMMEDIATE else MigrationMode.AUTOMATIC)

    /** Null until the SDK has answered. The screen is loading then, so the scheduled option never flashes enabled. */
    private val gate = MutableStateFlow<MigrationSetupGate?>(null)
    private val isKeystoneAccount = getSelectedWalletAccount.observe().map { it is KeystoneAccount }

    /** True while Next on the Sapling screen is being checked, which can include waiting for a sync to finish. */
    private val isConfirming = MutableStateFlow(false)

    init {
        if (saplingAccountKeyId != null) {
            gate.value =
                MigrationSetupGate.ScheduledPaused(
                    stringRes(DesignR.string.migrationSetup_saplingAutomaticUnavailable)
                )
            accountLce.execute { loadSaplingBalance(saplingAccountKeyId) }
        } else {
            accountLce.execute {
                getSelectedWalletAccount().requireSpendable()
                getOrchardBalance()
            }
            viewModelScope.launch { refreshGateWhileSyncing() }
            viewModelScope.launch { runCatching { migrationUpgradeNotice.clearSelected() } }
        }
    }

    /**
     * The Sapling funds the guard still allows to move. An entry that is no longer eligible (account switched,
     * a run already active, funds gone or suppressed) leaves the screen instead of offering a stale move. A sync that
     * outlasts the wait fails the load, which can be retried.
     */
    private suspend fun loadSaplingBalance(accountKeyId: String): Zatoshi {
        var eligibility = checkSaplingEligibility(accountKeyId)
        while (eligibility == SaplingEligibility.Rejected) {
            leaveUnlessCovered()
            eligibility = checkSaplingEligibility(accountKeyId)
        }
        val eligible = checkNotNull(eligibility as? SaplingEligibility.Eligible) { "The wallet is still syncing" }
        return checkNotNull(eligible.account.saplingBalance?.available) { "Sapling balance unavailable" }
    }

    /**
     * Leaves the Sapling screen. If it is not on top, returns once it is again, so the caller can check anew; if it
     * does leave, this never returns, as the view model is cleared.
     */
    private suspend fun leaveUnlessCovered() {
        val dropped = Job()
        navigationRouter.ifOnTop(SaplingMigrationSetupArgs::class, NavigationCommand.Back) { dropped.complete() }
        dropped.join()
        navigationRouter.awaitUncovered(SaplingMigrationSetupArgs::class)
    }

    /**
     * The guard's answer for [accountKeyId]. While the wallet is syncing, as it briefly does on every new block, waits
     * up to [SYNC_WAIT_TIMEOUT] for it to finish and asks the guard again. [SaplingEligibility.NotSynced] means the
     * sync outlasted the wait.
     */
    private suspend fun checkSaplingEligibility(accountKeyId: String): SaplingEligibility {
        val first = readSaplingEligibility(accountKeyId)
        if (first != SaplingEligibility.NotSynced) return first
        return withTimeoutOrNull(SYNC_WAIT_TIMEOUT) {
            var latest = first
            while (latest == SaplingEligibility.NotSynced && awaitSyncEnd()) {
                latest = readSaplingEligibility(accountKeyId)
            }
            // Not synced and not syncing either, such as stopped or disconnected: waiting will not help.
            latest.takeUnless { it == SaplingEligibility.NotSynced } ?: SaplingEligibility.Rejected
        } ?: SaplingEligibility.NotSynced
    }

    /** Suspends while the wallet is syncing; true when it ended up synced. */
    private suspend fun awaitSyncEnd(): Boolean {
        val snapshots = checkNotNull(walletSnapshotDataSource) { "WalletSnapshotDataSource is required" }.observe()
        return snapshots.first { it?.status != Synchronizer.Status.SYNCING }?.status == Synchronizer.Status.SYNCED
    }

    private suspend fun readSaplingEligibility(accountKeyId: String): SaplingEligibility {
        val guard = checkNotNull(saplingGuard) { "SaplingMigrationGuard is required for the Sapling migration" }
        return try {
            SaplingEligibility.Eligible(guard.requireEligible(accountKeyId))
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("SwallowedException") e: SaplingMigrationIneligibleException
        ) {
            if (e.reason == SaplingMigrationIneligibility.NOT_SYNCED) {
                SaplingEligibility.NotSynced
            } else {
                SaplingEligibility.Rejected
            }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception
        ) {
            SaplingEligibility.Rejected
        }
    }

    private val content: Flow<MigrationSetupState?> =
        combine(
            accountLce.state,
            selectedMode,
            isKeystoneAccount,
            exchangeRateRepository.state,
            gate,
        ) { lce, mode, isKeystone, rate, currentGate ->
            lce.success?.let { balance ->
                currentGate?.let {
                    createState(balance, effectiveMigrationMode(mode, it), isKeystone, rate, it)
                }
            }
        }

    val state: StateFlow<LceState<MigrationSetupState>> =
        combine(
            content,
            accountLce.loading,
            accountLce.error,
            gate,
            isConfirming,
        ) { setup, isLoading, error, currentGate, confirming ->
            LceState(
                content = setup?.copy(isConfirmLoading = confirming),
                isLoading = isLoading || currentGate == null,
                error = error?.let(::errorState),
            )
        }.stateIn(this)

    /** A failed Sapling load leaves nothing to show, so dismissing its error leaves the screen too. */
    private fun errorState(error: LceContent.Error) =
        errorStateMapper.mapToState(
            if (isSapling) {
                error.copy(
                    dismiss = {
                        error.dismiss()
                        navigationRouter.ifOnTop(SaplingMigrationSetupArgs::class, NavigationCommand.Back)
                    }
                )
            } else {
                error
            }
        )

    /** Asks again while the wallet has no chain tip, so the screen follows the first sync instead of staying stale. */
    private suspend fun refreshGateWhileSyncing() {
        do {
            val info = getMigrationGateInfo()
            gate.value = info.toSetupGate()
            if (info.isWalletTipUnknown) delay(GATE_RETRY_DELAY)
        } while (info.isWalletTipUnknown)
    }

    private fun createState(
        balance: Zatoshi,
        mode: MigrationMode,
        isKeystone: Boolean,
        exchangeRateState: ExchangeRateState,
        currentGate: MigrationSetupGate,
    ) = MigrationSetupState(
        orchardBalance = stringRes(balance),
        fiatBalance = fiatAmount(balance, exchangeRateState),
        isKeystone = isKeystone,
        mode = mode,
        onModeChange = ::onModeChange,
        onFindOutMore = ::onFindOutMore,
        onConfirm = ::onConfirm,
        back = predictiveBack,
        gate = currentGate,
        isSapling = isSapling,
    )

    /** The Sapling move has no scheduled lane, so only the immediate option can be picked there. */
    private fun onModeChange(mode: MigrationMode) {
        if (isSapling && mode != MigrationMode.IMMEDIATE) return
        selectedMode.value = mode
    }

    private fun fiatAmount(zatoshi: Zatoshi, exchangeRateState: ExchangeRateState): StringResource? {
        val data = exchangeRateState as? ExchangeRateState.Data ?: return null
        val conversion = data.currencyConversion ?: return null
        return stringResByDynamicCurrencyNumber(
            amount =
                zatoshi
                    .convertZatoshiToZec()
                    .multiply(BigDecimal(conversion.priceOfZec), MathContext.DECIMAL128),
            ticker = data.expectedCurrency.symbol,
        )
    }

    private fun onFindOutMore() =
        navigationRouter.forward(ExternalUrl("https://support.zodl.com/article/42-moving-your-funds-to-ironwood"))

    private fun onConfirm() {
        if (saplingAccountKeyId != null) {
            onConfirmSapling(saplingAccountKeyId)
            return
        }
        val currentGate = gate.value ?: return
        when (effectiveMigrationMode(selectedMode.value, currentGate)) {
            MigrationMode.IMMEDIATE -> {
                viewModelScope.launch {
                    navigationRouter.forward(
                        getMigrationPrivacyOrReviewDestination(mode = MigrationMode.IMMEDIATE)
                    )
                }
            }

            MigrationMode.AUTOMATIC -> {
                navigationRouter.forward(MigrationHowItWorksArgs)
            }
        }
    }

    /**
     * Re-checks the guard before moving on, so a tap on a screen that went stale never reaches the review. The result
     * is ignored if the screen is no longer on top; a sync that outlasts the wait keeps the screen for another try.
     */
    private fun onConfirmSapling(accountKeyId: String) {
        if (isConfirming.value) return
        isConfirming.value = true
        viewModelScope.launch {
            try {
                val command =
                    when (checkSaplingEligibility(accountKeyId)) {
                        is SaplingEligibility.Eligible -> {
                            val destination =
                                getMigrationPrivacyOrReviewDestination(
                                    mode = MigrationMode.IMMEDIATE,
                                    saplingAccountKeyId = accountKeyId,
                                )
                            NavigationCommand.Forward(listOf(destination))
                        }

                        SaplingEligibility.Rejected -> {
                            NavigationCommand.Back
                        }

                        SaplingEligibility.NotSynced -> {
                            null
                        }
                    }
                command?.let { navigationRouter.ifOnTop(SaplingMigrationSetupArgs::class, it) }
            } finally {
                isConfirming.value = false
            }
        }
    }

    private fun onBack() = navigationRouter.back()

    private companion object {
        val GATE_RETRY_DELAY = 3.seconds
        val SYNC_WAIT_TIMEOUT = 30.seconds
    }
}

private sealed interface SaplingEligibility {
    data class Eligible(
        val account: ZodlAccount
    ) : SaplingEligibility

    data object Rejected : SaplingEligibility

    data object NotSynced : SaplingEligibility
}

/**
 * The option the screen acts on: the single-transaction one while the scheduled lane is paused for
 * NU7, otherwise what the user picked.
 */
internal fun effectiveMigrationMode(
    selected: MigrationMode,
    gate: MigrationSetupGate,
): MigrationMode =
    when (gate) {
        is MigrationSetupGate.ScheduledPaused -> MigrationMode.IMMEDIATE
        MigrationSetupGate.Open -> selected
    }

/**
 * Maps what the SDK's NU7 gate allows to the setup screen's gate. Only the date is shown: the estimate can be
 * weeks away, so a time of day would claim precision it does not have.
 */
internal fun MigrationGateInfo.toSetupGate(): MigrationSetupGate {
    val date =
        estimatedActivation?.let {
            stringRes(
                DateTimeFormatter
                    .ofLocalizedDate(FormatStyle.MEDIUM)
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochSecond(it.epochSeconds))
            )
        }
    return when {
        isWalletTipUnknown -> {
            MigrationSetupGate.ScheduledPaused(stringRes(DesignR.string.migrationTipUnavailable_title))
        }

        !isScheduledLaneAvailable -> {
            MigrationSetupGate.ScheduledPaused(
                if (date == null) {
                    stringRes(DesignR.string.migrationSetup_automaticPausedSubtitleNoDate)
                } else {
                    stringRes(DesignR.string.migrationSetup_automaticPausedSubtitle, date)
                }
            )
        }

        else -> {
            MigrationSetupGate.Open
        }
    }
}
