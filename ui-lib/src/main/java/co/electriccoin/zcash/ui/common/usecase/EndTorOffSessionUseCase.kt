package co.electriccoin.zcash.ui.common.usecase

import androidx.annotation.VisibleForTesting
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepository
import co.electriccoin.zcash.ui.common.repository.SubmitProposalState
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Turns a Tor that is off only for the app session on again when that session ends. The process can outlive the
 * session, so the end is both when the app is closed and when it is started anew.
 *
 * That rebuilds the Synchronizer, so it waits for a transaction that is being created or broadcast. Unlike
 * [GetSendInProgressUseCase] it does not wait for an open proposal or a result, which
 * would keep Tor off for as long as they are left behind.
 */
class EndTorOffSessionUseCase(
    private val isTorEnabledStorageProvider: IsTorEnabledStorageProvider,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val keystoneProposalRepository: KeystoneProposalRepository,
    private val ledgerProposalPipeline: LedgerProposalPipeline,
    private val migrationSendRepository: MigrationSendRepository,
) {
    /** Outlives the Activity that is finishing. */
    @VisibleForTesting
    internal var scope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private var ending: Job? = null

    fun onAppStarted() = endSession()

    fun onAppFinished() = endSession()

    /** Ends the session before it returns when nothing is being sent. */
    private fun endSession() {
        ending?.cancel()
        val offSession = isTorEnabledStorageProvider.offSession ?: return
        if (isSending()) {
            ending =
                scope.launch {
                    observeIsSending().first { !it }
                    isTorEnabledStorageProvider.endSession(offSession)
                }
        } else {
            isTorEnabledStorageProvider.endSession(offSession)
        }
    }

    private fun submitStates() =
        listOf(
            zashiProposalRepository.submitState,
            keystoneProposalRepository.submitState,
            ledgerProposalPipeline.submitState,
        )

    private fun isSending() =
        migrationSendRepository.isSendingNow || submitStates().any { it.value == SubmitProposalState.Submitting }

    private fun observeIsSending(): Flow<Boolean> =
        combine(
            combine(submitStates()) { states -> states.any { it == SubmitProposalState.Submitting } },
            migrationSendRepository.isSending,
        ) { isSubmitting, isMigrationSending -> isSubmitting || isMigrationSending }
}
