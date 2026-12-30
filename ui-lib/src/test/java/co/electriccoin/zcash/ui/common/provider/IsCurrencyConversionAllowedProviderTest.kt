package co.electriccoin.zcash.ui.common.provider

import cash.z.ecc.android.sdk.model.PersistableWallet
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class IsCurrencyConversionAllowedProviderTest {
    private val wallet = MutableSharedFlow<PersistableWallet?>(replay = 1)

    /** The effective setting: null was read and never set, false also stands for a Tor that is off for the session. */
    private val tor = MutableSharedFlow<Boolean?>(replay = 1)
    private val provider =
        IsCurrencyConversionAllowedProvider(
            isTorEnabledStorageProvider = mockk { every { observe() } returns tor },
            isPrivateConnectionInUseProvider =
                IsPrivateConnectionInUseProvider(
                    persistableWalletProvider = mockk { every { persistableWallet } returns wallet },
                    lightWalletEndpointProvider =
                        mockk {
                            every { isOhttpGateway(any()) } answers {
                                firstArg<LightWalletEndpoint>().host == GATEWAY
                            }
                            coEvery { usesIndependentRelay(GATEWAY) } returns true
                        }
                )
        )

    @Test
    fun onlyAPublicOrOwnServerWithoutTorIsNotAllowed() =
        runTest {
            val values = observed()
            for ((isTorEnabled, host, isAllowed) in listOf(
                Triple(true, GATEWAY, true),
                Triple(true, PUBLIC, true),
                Triple(false, GATEWAY, true),
                Triple(false, PUBLIC, false),
                Triple(null, GATEWAY, true),
                Triple(null, OWN, false),
            )) {
                use(host)
                tor.emit(isTorEnabled)
                runCurrent()
                assertEquals(isAllowed, values.last(), "Tor $isTorEnabled on $host")
            }
        }

    @Test
    fun nothingIsClaimedUntilBothTheWalletAndTheTorSettingAreRead() =
        runTest {
            val values = observed()
            tor.emit(false)
            runCurrent()
            assertEquals(emptyList(), values)

            use(GATEWAY)
            assertEquals(listOf(true), values)
        }

    @Test
    fun withoutAWalletOnlyTorDecides() =
        runTest {
            val values = observed()
            wallet.emit(null)
            tor.emit(null)
            runCurrent()
            assertEquals(listOf(false), values)
        }

    @Test
    fun aPublicFallbackPausesUntilTheWalletIsBackOnTheGateway() =
        runTest {
            val values = observed()
            tor.emit(false)
            use(GATEWAY)
            use(PUBLIC)
            use(GATEWAY)
            assertEquals(listOf(true, false, true), values)
        }

    @Test
    fun turningTorOffOnThePrivateConnectionIsNoChange() =
        runTest {
            val values = observed()
            use(GATEWAY)
            tor.emit(true)
            runCurrent()
            tor.emit(false)
            runCurrent()
            assertEquals(listOf(true), values)
        }

    private fun TestScope.observed(): List<Boolean> {
        val values = mutableListOf<Boolean>()
        backgroundScope.launch { provider.observe().toList(values) }
        runCurrent()
        return values
    }

    private suspend fun TestScope.use(host: String) {
        wallet.emit(mockk { every { endpoint } returns LightWalletEndpoint(host, port = 443, isSecure = true) })
        runCurrent()
    }

    private companion object {
        const val GATEWAY = "gateway.example"
        const val PUBLIC = "zec.rocks"
        const val OWN = "own.example"
    }
}
