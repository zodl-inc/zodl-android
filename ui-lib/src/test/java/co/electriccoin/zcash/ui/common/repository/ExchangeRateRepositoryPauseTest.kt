package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.FiatCurrency
import cash.z.ecc.android.sdk.model.FiatCurrencyConversion
import co.electriccoin.zcash.ui.common.datasource.ExchangeRateDataSource
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

/** No rate is requested or shown while currency conversion would expose the IP address, and it resumes by itself. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExchangeRateRepositoryPauseTest {
    private val optedIn = MutableStateFlow<Boolean?>(true)
    private val fiat = MutableStateFlow<FiatCurrency?>(null)
    private val tor = MutableStateFlow<Boolean?>(false)
    private val allowed = MutableSharedFlow<Boolean>(replay = 1)
    private val states = mutableListOf<ExchangeRateState>()
    private var requests = 0
    private var lookup: suspend () -> FiatCurrencyConversion = { rate(FIRST_PRICE) }

    @Test
    fun nothingIsRequestedAndItLoadsWhileItIsNotKnownWhetherItIsAllowed() =
        runTest {
            repository()
            advanceTimeBy(10.minutes)

            assertEquals(0, requests)
            assertTrue(assertIs<ExchangeRateState.Data>(states.last()).isLoading)
            assertFalse(ExchangeRateState.Paused in states)
        }

    @Test
    fun nothingRequestsARateWhilePaused() =
        runTest {
            allowed.emit(false)
            val repository = repository()
            repository.refreshExchangeRateUsd()
            fiat.value = FiatCurrency("EUR")
            advanceTimeBy(30.minutes)

            assertEquals(ExchangeRateState.Paused, states.last())
            assertEquals(0, requests)
        }

    @Test
    fun aPauseDropsTheRateAndItsEndLoadsANewOneAtOnce() =
        runTest {
            allowed.emit(true)
            repository()
            assertEquals(FIRST_PRICE, price())

            allowed.emit(false)
            runCurrent()
            assertEquals(ExchangeRateState.Paused, states.last())

            states.clear()
            val answer = CompletableDeferred<FiatCurrencyConversion>()
            lookup = { answer.await() }
            allowed.emit(true)
            runCurrent()
            assertEquals(2, requests)
            assertTrue(assertIs<ExchangeRateState.Data>(states.last()).isLoading)
            assertTrue(states.all { (it as? ExchangeRateState.Data)?.currencyConversion == null })

            answer.complete(rate(SECOND_PRICE))
            runCurrent()
            assertEquals(SECOND_PRICE, price())
        }

    @Test
    fun aRunningLookupIsCancelledByAPause() =
        runTest {
            var isCancelled = false
            lookup = {
                try {
                    awaitCancellation()
                } finally {
                    isCancelled = true
                }
            }
            allowed.emit(true)
            repository()
            assertEquals(1, requests)

            allowed.emit(false)
            runCurrent()
            assertTrue(isCancelled)
            assertEquals(ExchangeRateState.Paused, states.last())
        }

    @Test
    fun theRetriesOfAFailedLookupStopWithAPause() =
        runTest {
            lookup = { throw IOException("Connection reset") }
            allowed.emit(true)
            repository()
            allowed.emit(false)
            advanceTimeBy(30.minutes)

            assertEquals(1, requests)
        }

    /** Tor is noticed off before the pause is, and asks for the missing rate at once. */
    @Test
    fun theLookupOfATorChangeWaitsForThePauseItCauses() =
        runTest {
            tor.value = true
            lookup = { awaitCancellation() }
            allowed.emit(true)
            var isAllowedNow = true
            val repository = repository { isAllowedNow }
            assertEquals(1, requests)

            isAllowedNow = false
            tor.value = false
            runCurrent()
            assertEquals(1, requests)

            allowed.emit(false)
            runCurrent()
            assertEquals(1, requests)
            assertEquals(ExchangeRateState.Paused, repository.state.value)
        }

    @Test
    fun turningTorOffOnThePrivateConnectionIsNoPause() =
        runTest {
            tor.value = true
            allowed.emit(true)
            repository()
            tor.value = false
            runCurrent()

            assertEquals(FIRST_PRICE, price())
            assertEquals(1, requests)
            assertFalse(ExchangeRateState.Paused in states)
        }

    @Test
    fun aChoiceThatIsOffStaysOffWhateverIsAllowed() =
        runTest {
            optedIn.value = false
            allowed.emit(false)
            repository()
            assertEquals(ExchangeRateState.OptedOut, states.last())

            allowed.emit(true)
            runCurrent()
            assertEquals(ExchangeRateState.OptedOut, states.last())
            assertEquals(0, requests)
        }

    private fun price() =
        assertIs<ExchangeRateState.Data>(states.last())
            .also { assertNull(it.error) }
            .currencyConversion
            ?.priceOfZec

    private fun rate(price: Double) = FiatCurrencyConversion(timestamp = Clock.System.now(), priceOfZec = price)

    /** [isAllowedNow] is what a request reads, apart from [allowed], which the repository follows. */
    private fun TestScope.repository(isAllowedNow: (() -> Boolean)? = null): ExchangeRateRepository {
        var observations = 0
        val repository =
            ExchangeRateRepositoryImpl(
                isExchangeRateEnabledStorageProvider = mockk { every { observe() } returns optedIn },
                preferredFiatProvider = mockk { every { observe() } returns fiat },
                exchangeRateDataSource =
                    mockk<ExchangeRateDataSource> {
                        coEvery { getExchangeRate(any()) } coAnswers {
                            requests++
                            lookup()
                        }
                    },
                synchronizerProvider = mockk(),
                isTorEnabledStorageProvider = mockk { every { observe() } returns tor },
                isCurrencyConversionAllowedProvider =
                    mockk {
                        every { observe() } answers {
                            if (isAllowedNow == null || observations++ == 0) {
                                allowed
                            } else {
                                MutableStateFlow(isAllowedNow())
                            }
                        }
                    },
                scope = backgroundScope,
            )
        backgroundScope.launch { repository.state.collect { states += it } }
        runCurrent()
        return repository
    }

    private companion object {
        const val FIRST_PRICE = 50.0
        const val SECOND_PRICE = 60.0
    }
}
