package co.electriccoin.zcash.ui.screen.migration.privacy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.provider.IsMigrationTorEnabledStorageProvider
import co.electriccoin.zcash.ui.design.component.CheckboxState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.error.ErrorArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import co.electriccoin.zcash.ui.screen.migration.battery.MigrationBatteryArgs
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import co.electriccoin.zcash.ui.design.R as DesignR

class MigrationPrivacyVM(
    private val args: MigrationPrivacyArgs,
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

    // Starts from the account's saved migration choice (ON when unset), independent of the global
    // setting. Null until loaded, so nothing can be confirmed before the saved value is known.
    private val useTor = MutableStateFlow<Boolean?>(null)

    private var confirmJob: Job? = null

    init {
        viewModelScope.launch {
            useTor.value =
                try {
                    isMigrationTorEnabledStorageProvider.get(accountKeyId.await())
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception
                ) {
                    Twig.error(e) { "Unable to read the migration Tor choice" }
                    true
                }
        }
    }

    val state: StateFlow<MigrationPrivacyState?> =
        useTor
            .filterNotNull()
            .map { tor ->
                MigrationPrivacyState(
                    body =
                        when (args.mode) {
                            MigrationMode.IMMEDIATE -> stringRes(DesignR.string.migrationPrivacy_bodyImmediate)
                            MigrationMode.AUTOMATIC -> stringRes(DesignR.string.migrationPrivacy_bodyAutomatic)
                        },
                    checkbox =
                        CheckboxState(
                            title = stringRes(DesignR.string.migration_common_enableTorProtectionTitle),
                            subtitle = stringRes(DesignR.string.migration_common_torCheckboxSubtitle),
                            isChecked = tor,
                            onClick = { onTorToggle(!tor) },
                        ),
                    onConfirm = ::onConfirm,
                    back = predictiveBack,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
                initialValue = null,
            )

    // Only updates local VM state — this is a migration-scoped choice, not a global app setting,
    // and it must not be persisted until the user actually taps Confirm (previously this stored
    // to the global Tor setting as a side effect of every toggle, before the user had committed to
    // a choice).
    private fun onTorToggle(enabled: Boolean) {
        useTor.value = enabled
    }

    private fun onConfirm() {
        val chosenUseTor = useTor.value ?: return
        if (confirmJob?.isActive == true) return
        confirmJob = viewModelScope.launch { storeAndContinue(chosenUseTor) }
    }

    // Navigates only once the choice is saved; on failure the sheet stays up for another attempt.
    private suspend fun storeAndContinue(chosenUseTor: Boolean) {
        try {
            val key = accountKeyId.await()
            isMigrationTorEnabledStorageProvider.store(key, chosenUseTor)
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

    private fun onBack() {
        confirmJob?.cancel()
        navigationRouter.back()
    }
}
