package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.PersistableWallet
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.zcash.ui.common.provider.IsPrivateConnectionInUseProvider
import co.electriccoin.zcash.ui.common.provider.LightWalletEndpointProvider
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
class GetPrivateConnectionInUseUseCaseTest {
    private val wallet = MutableSharedFlow<PersistableWallet?>()
    private var isRelayIndependent = true
    private val lightWalletEndpointProvider =
        mockk<LightWalletEndpointProvider> {
            every { isOhttpGateway(any()) } answers { firstArg<LightWalletEndpoint>().host == GATEWAY }
            coEvery { usesIndependentRelay(GATEWAY) } answers { isRelayIndependent }
        }
    private val getPrivateConnectionInUse =
        GetPrivateConnectionInUseUseCase(
            IsPrivateConnectionInUseProvider(
                persistableWalletProvider = mockk { every { persistableWallet } returns wallet },
                lightWalletEndpointProvider = lightWalletEndpointProvider,
            )
        )

    @Test
    fun nothingIsClaimedUntilTheWalletIsLoaded() =
        runTest {
            val values = observed()
            assertEquals(emptyList(), values)

            wallet.emit(null)
            runCurrent()
            assertEquals(listOf(false), values)
        }

    @Test
    fun aPublicOrACustomServerIsNotPrivate() =
        runTest {
            val values = observed()
            use(PUBLIC)
            use("custom.example")
            assertEquals(listOf(false), values)
        }

    /** The connection mode is no input at all: only the endpoint that the fallback has stored counts. */
    @Test
    fun aPublicFallbackIsNotPrivateUntilTheWalletIsBackOnTheGateway() =
        runTest {
            val values = observed()
            use(GATEWAY)
            assertEquals(listOf(true), values)
            use(PUBLIC)
            assertEquals(listOf(true, false), values)
            use(GATEWAY)
            assertEquals(listOf(true, false, true), values)
        }

    @Test
    fun aGatewayBehindARelayThatIsNotIndependentIsNotPrivate() =
        runTest {
            isRelayIndependent = false
            val values = observed()
            use(GATEWAY)
            assertEquals(listOf(false), values)
        }

    private fun TestScope.observed(): List<Boolean> {
        val values = mutableListOf<Boolean>()
        backgroundScope.launch { getPrivateConnectionInUse.observe().toList(values) }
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
    }
}
