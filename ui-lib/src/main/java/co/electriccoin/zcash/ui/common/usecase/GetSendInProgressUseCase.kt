package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.common.repository.MigrationSendRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * Whether a transaction or a migration send is in progress. Turning Tor on or off rebuilds the Synchronizer, which must
 * not happen then.
 */
class GetSendInProgressUseCase(
    private val automaticServerRepository: AutomaticServerRepository,
    private val migrationSendRepository: MigrationSendRepository,
) {
    suspend operator fun invoke(): Boolean = observe().first()

    fun observe(): Flow<Boolean> =
        combine(
            automaticServerRepository.isTransactionInProgress,
            migrationSendRepository.isSending
        ) { isTransactionInProgress, isMigrationSending -> isTransactionInProgress || isMigrationSending }
            .distinctUntilChanged()
}
