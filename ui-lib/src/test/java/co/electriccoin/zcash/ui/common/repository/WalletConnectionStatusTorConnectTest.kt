package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Pending
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.Reconnecting
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus.UpToDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * MOB-2338: a connect over Tor waits for Tor's bootstrap before [walletConnectionStatusFlow] reports a problem, and
 * only a connect does. The same connects without Tor are here too, for the contrast.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalletConnectionStatusTorConnectTest : WalletConnectionStatusTestBase() {
    @Test
    fun `a launch over Tor blames the server only after the longer delay`() =
        runTest {
            torEnabled.value = true
            snapshots.value = initializing
            start()
            assertTurnsInto(connecting, 2_000)
            assertTurnsInto(stillConnecting, 15_000)
            assertTurnsInto(serverUnreachable, 75_000)
        }

    @Test
    fun `a launch without Tor keeps the shorter delay`() =
        runTest {
            snapshots.value = initializing
            start()
            assertTurnsInto(connecting, 2_000)
            assertTurnsInto(stillConnecting, 15_000)
            assertTurnsInto(serverUnreachable, 30_000)
        }

    @Test
    fun `a launch over Tor on an unconfirmed network is offline only after the longer grace and stays so`() =
        runTest {
            torEnabled.value = true
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            assertTurnsInto(connecting, 2_000)
            assertTurnsInto(stillConnecting, 15_000)
            assertTurnsInto(offline, 75_000)

            at(80_000)
            snapshots.value = staleSyncing
            at(85_000)
            snapshots.value = staleDisconnected
            at(90_000)
            snapshots.value = initializing
            at(300_000)
            assertEquals(listOf(Pending, connecting, stillConnecting, offline), seen)
        }

    @Test
    fun `a launch without Tor on an unconfirmed network keeps the shorter grace`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            at(15_000)
            assertEquals(stillConnecting, latest)
            assertTurnsInto(offline, 20_000)
        }

    @Test
    fun `a mid-session loss keeps its times over Tor`() =
        runTest {
            torEnabled.value = true
            startUpToDate()
            at(10_000)
            snapshots.value = disconnected
            runCurrent()
            assertTurnsInto(Reconnecting, 15_000)
            assertTurnsInto(serverUnreachable, 20_000)
        }

    @Test
    fun `an unconfirmed network mid-session keeps the shorter grace over Tor`() =
        runTest {
            torEnabled.value = true
            startUpToDate()
            at(10_000)
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = disconnected
            runCurrent()
            assertTurnsInto(Reconnecting, 15_000)
            assertTurnsInto(offline, 30_000)
        }

    @Test
    fun `no network at a launch over Tor is offline at once`() =
        runTest {
            torEnabled.value = true
            network.value = NetworkState.NONE
            snapshots.value = initializing
            start()
            assertEquals(offline, latest)
        }

    @Test
    fun `a return after a long stop over Tor gets the longer delay`() =
        runTest {
            torEnabled.value = true
            startUpToDate()
            at(10_000)
            leave()
            at(600_000)
            comeBack()
            assertEquals(UpToDate, latest)
            at(602_000)
            snapshots.value = staleSyncing
            runCurrent()
            assertEquals(connecting, latest)
            assertTurnsInto(stillConnecting, 615_000)
            assertTurnsInto(serverUnreachable, 675_000)
        }

    @Test
    fun `a return after a long stop over Tor on an unconfirmed network gets the longer grace`() =
        runTest {
            torEnabled.value = true
            startUpToDate()
            snapshots.value = disconnected
            network.value = NetworkState.UNCONFIRMED
            at(10_000)
            leave()
            at(600_000)
            comeBack()
            at(602_000)
            snapshots.value = staleDisconnected
            runCurrent()
            assertEquals(connecting, latest)
            assertTurnsInto(stillConnecting, 615_000)
            assertTurnsInto(offline, 675_000)
        }

    @Test
    fun `a launch over Tor left while still connecting starts again on the return`() =
        runTest {
            torEnabled.value = true
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = staleSyncing
            start()
            at(60_000)
            assertEquals(stillConnecting, latest)
            leave()
            at(600_000)
            assertEquals(stillConnecting, latest)

            comeBack()
            assertEquals(Pending, latest)
            assertTurnsInto(connecting, 602_000)
            assertTurnsInto(stillConnecting, 615_000)
            assertTurnsInto(offline, 675_000)
        }

    @Test
    fun `a Tor setting that arrives after the launch gives it the Tor times from its start`() =
        runTest {
            snapshots.value = initializing
            start()
            at(500)
            torEnabled.value = true
            assertTurnsInto(connecting, 2_000)
            assertTurnsInto(stillConnecting, 15_000)
            assertTurnsInto(serverUnreachable, 75_000)
        }

    @Test
    fun `a Tor setting that arrives late also moves the unconfirmed grace`() =
        runTest {
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            at(16_000)
            torEnabled.value = true
            assertTurnsInto(offline, 75_000)
        }

    @Test
    fun `turning Tor off during a launch keeps the times the launch has`() =
        runTest {
            torEnabled.value = true
            snapshots.value = initializing
            start()
            at(40_000)
            torEnabled.value = false
            assertTurnsInto(serverUnreachable, 75_000)
        }

    @Test
    fun `a network that turns unconfirmed late in a connect over Tor is offline after the usual grace`() =
        runTest {
            torEnabled.value = true
            snapshots.value = initializing
            start()
            at(70_000)
            network.value = NetworkState.UNCONFIRMED
            at(89_999)
            assertEquals(stillConnecting, latest)
            at(90_000)
            assertEquals(offline, latest)
            assertFalse(serverUnreachable in seen)
        }

    @Test
    fun `a network that turns unconfirmed after the server was blamed over Tor is offline after the usual grace`() =
        runTest {
            torEnabled.value = true
            snapshots.value = initializing
            start()
            at(80_000)
            assertEquals(serverUnreachable, latest)
            network.value = NetworkState.UNCONFIRMED
            at(99_999)
            assertEquals(stillConnecting, latest)
            at(100_000)
            assertEquals(offline, latest)
        }

    @Test
    fun `a network confirmed during a launch over Tor does not shorten it`() =
        runTest {
            torEnabled.value = true
            network.value = NetworkState.UNCONFIRMED
            snapshots.value = initializing
            start()
            at(50_000)
            network.value = NetworkState.ONLINE
            assertTurnsInto(serverUnreachable, 75_000)
            assertFalse(offline in seen)
        }
}
