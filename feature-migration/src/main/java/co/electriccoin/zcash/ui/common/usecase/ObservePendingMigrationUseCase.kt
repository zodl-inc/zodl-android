package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.AccountUuid
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

/**
 * Whether an account has a migration transaction that is neither mined nor expired. While it does, no new migration
 * may be offered or started for that account; other accounts and unrelated payments do not count.
 */
class ObservePendingMigrationUseCase(
    private val synchronizerProvider: SynchronizerProvider,
) {
    /** Null while unknown: no synchronizer yet, or the read failed. Callers must treat null like true. */
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(accountUuid: AccountUuid): Flow<Boolean?> =
        synchronizerProvider.synchronizer
            .flatMapLatest { synchronizer ->
                if (synchronizer == null) {
                    flowOf(null)
                } else {
                    flow<Boolean?> { emitAll(synchronizer.hasPendingMigration(accountUuid)) }
                        .catch { emit(null) }
                }
            }.distinctUntilChanged()

    /**
     * Returns only when [accountUuid] is known to have no pending migration.
     *
     * @throws PendingMigrationException when it has one.
     * @throws IllegalStateException when that cannot be told.
     */
    @Suppress("TooGenericExceptionCaught", "ThrowsCount")
    suspend fun requireNone(accountUuid: AccountUuid) {
        val hasPending =
            try {
                synchronizerProvider.getSynchronizerOrNull()?.hasPendingMigration(accountUuid)?.first()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IllegalStateException("Pending migration state could not be read", e)
            }
        if (hasPending == true) throw PendingMigrationException()
        checkNotNull(hasPending) { "Pending migration state is unknown" }
    }
}

/** An account has a migration transaction that is known to be neither mined nor expired. */
class PendingMigrationException : IllegalStateException("A migration is pending")
