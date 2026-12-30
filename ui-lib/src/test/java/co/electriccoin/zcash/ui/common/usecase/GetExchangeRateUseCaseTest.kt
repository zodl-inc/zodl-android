package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class GetExchangeRateUseCaseTest {
    @Test
    fun theFirstRateStaysUntilAPauseDropsItForGood() =
        runTest {
            val first = ExchangeRateState.Data(isStale = false, onRefresh = {})
            val state = MutableStateFlow<ExchangeRateState>(first)
            val seen = mutableListOf<ExchangeRateState>()
            backgroundScope.launch {
                GetExchangeRateUseCase(mockk { every { this@mockk.state } returns state }).observe().toList(seen)
            }
            runCurrent()

            for (next in listOf(first.copy(isStale = true), ExchangeRateState.Paused, first)) {
                state.value = next
                runCurrent()
            }

            assertEquals(listOf(first, ExchangeRateState.Paused), seen)
        }
}
