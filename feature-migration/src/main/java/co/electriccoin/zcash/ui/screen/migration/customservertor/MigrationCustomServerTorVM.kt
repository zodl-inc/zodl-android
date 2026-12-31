package co.electriccoin.zcash.ui.screen.migration.customservertor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.provider.IsMigrationTorEnabledStorageProvider
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.chooseserver.ChooseServerArgs
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.migration.battery.MigrationBatteryArgs
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import co.electriccoin.zcash.ui.design.R as DesignR

class MigrationCustomServerTorVM(
    private val args: MigrationCustomServerTorArgs,
    private val navigationRouter: NavigationRouter,
    private val isMigrationTorEnabledStorageProvider: IsMigrationTorEnabledStorageProvider,
    private val navigateToError: NavigateToErrorUseCase,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    // Pinned when the sheet opens, so a later account switch can't redirect the write.
    private val accountKeyId =
        viewModelScope.async {
            args.saplingAccountKeyId ?: isMigrationTorEnabledStorageProvider.currentAccountKeyId()
        }

    private var continueJob: Job? = null

    val state: StateFlow<MigrationCustomServerTorState?> =
        flowOf(
            MigrationCustomServerTorState(
                body =
                    when (args.mode) {
                        MigrationMode.IMMEDIATE -> stringRes(DesignR.string.migrationCustomServerTor_bodyImmediate)
                        MigrationMode.AUTOMATIC -> stringRes(DesignR.string.migrationCustomServerTor_bodyAutomatic)
                    },
                riskBody =
                    when (args.mode) {
                        MigrationMode.IMMEDIATE -> stringRes(DesignR.string.migrationCustomServerTor_riskBodyImmediate)
                        MigrationMode.AUTOMATIC -> stringRes(DesignR.string.migrationCustomServerTor_riskBodyAutomatic)
                    },
                onContinueWithoutTor = ::onContinueWithoutTor,
                onSwitchServer = ::onSwitchServer,
                back = predictiveBack,
            )
        ).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null,
        )

    private fun onContinueWithoutTor() {
        if (continueJob?.isActive == true) return
        continueJob = viewModelScope.launch { storeAndContinue() }
    }

    // Navigates only once the choice is saved; on failure the sheet stays up for another attempt.
    private suspend fun storeAndContinue() {
        // Persists the migration-scoped Tor setting so subsequent broadcasts for this account don't
        // keep retrying Tor against a custom server that was just confirmed not to support it —
        // mirrors MigrationPrivacyVM.onConfirm() / MigrationTorFailureVM.onContinueWithoutTor().
        try {
            val key = accountKeyId.await()
            isMigrationTorEnabledStorageProvider.store(key, false)
            // The Orchard flow continues with the selected account, so it must still be the same one.
            if (args.saplingAccountKeyId == null &&
                isMigrationTorEnabledStorageProvider.currentAccountKeyId() != key
            ) {
                navigationRouter.back()
                return
            }
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Twig.error(e) { "Unable to save the migration Tor choice" }
            navigateToError(ErrorArgs.General(e))
            return
        }
        navigationRouter.forward(
            when (args.mode) {
                MigrationMode.IMMEDIATE -> {
                    MigrationReviewArgs(mode = args.mode, saplingAccountKeyId = args.saplingAccountKeyId)
                }

                MigrationMode.AUTOMATIC -> {
                    MigrationBatteryArgs
                }
            }
        )
    }

    private fun onSwitchServer() {
        continueJob?.cancel()
        navigationRouter.forward(ChooseServerArgs)
    }

    private fun onBack() {
        continueJob?.cancel()
        navigationRouter.back()
    }
}
