package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.repository.ExchangeRateRepository
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.runningReduce

class GetExchangeRateUseCase(
    private val exchangeRateRepository: ExchangeRateRepository
) {
    /**
     * The exchange rate when the collection starts. It stays the same until a pause of currency conversion drops it.
     * Only a new collection, such as after a longer time in the background, takes the rate anew.
     */
    fun observe(): Flow<ExchangeRateState> =
        exchangeRateRepository.state
            .runningReduce { shown, current -> if (current == ExchangeRateState.Paused) current else shown }
            .distinctUntilChanged()
}
