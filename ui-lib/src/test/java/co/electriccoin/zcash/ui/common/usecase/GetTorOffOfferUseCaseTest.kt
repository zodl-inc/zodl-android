package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.NetworkState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** MOB-3122: a phone that is not online is never offered to give up Tor. */
@OptIn(ExperimentalCoroutinesApi::class)
class GetTorOffOfferUseCaseTest {
    private val network = MutableStateFlow(NetworkState.ONLINE)

    private val getTorOffOffer =
        GetTorOffOfferUseCase(networkConnectivityProvider = mockk { every { observeNetworkState() } returns network })

    @Test
    fun onlyAnOnlinePhoneGetsTheOffer() =
        runTest {
            for (state in NetworkState.entries) {
                network.value = state
                assertEquals(state == NetworkState.ONLINE, getTorOffOffer(), "$state")
            }
        }

    @Test
    fun theOfferFollowsTheNetwork() =
        runTest {
            val offers = mutableListOf<Boolean>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                getTorOffOffer.observe().toList(offers)
            }

            network.value = NetworkState.NONE
            network.value = NetworkState.UNCONFIRMED
            network.value = NetworkState.ONLINE

            assertEquals(listOf(true, false, true), offers)
        }
}
