package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.TransactionRepository
import co.electriccoin.zcash.ui.common.repository.isTPQMove
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Whether the selected account has a move of funds to its PQ transparent address that is still pending, recognised as
 * the Activity list does ([co.electriccoin.zcash.ui.common.repository.isTPQMove]). Only pending sends that put funds at
 * the PQ address are looked up in the metadata, to tell a move from a swap. Null while the transaction list has not
 * loaded yet: an unknown list is not "no pending move", so callers keep the move entry points hidden until it is known.
 */
class GetIsTPQMovePendingUseCase(
    private val transactionRepository: TransactionRepository,
    private val metadataRepository: MetadataRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<Boolean?> =
        transactionRepository.transactions
            .map { transactions ->
                transactions?.filter { it is SendTransaction.Pending && it.overview.tpqReceived != null }
            }.distinctUntilChanged()
            .flatMapLatest { candidates ->
                when {
                    candidates == null -> {
                        flowOf(null)
                    }

                    candidates.isEmpty() -> {
                        flowOf(false)
                    }

                    else -> {
                        combine(
                            candidates.map { transaction ->
                                metadataRepository
                                    .observeTransactionMetadata(transaction)
                                    .map { transaction.isTPQMove(it) }
                            }
                        ) { isMove -> isMove.any { it } }
                    }
                }
            }.distinctUntilChanged()
}
