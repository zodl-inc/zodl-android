package co.electriccoin.zcash.ui.screen.connectledger.verifyaddress

import android.app.Application
import cash.z.ecc.android.sdk.exception.LedgerException
import co.electriccoin.zcash.ledger.R
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.model.LedgerKeyNotFromDeviceException
import co.electriccoin.zcash.ui.common.model.LedgerPairingTimedOutException
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairing
import co.electriccoin.zcash.ui.common.usecase.CompleteLedgerPairingResult
import co.electriccoin.zcash.ui.common.usecase.CompleteLedgerPairingUseCase
import co.electriccoin.zcash.ui.common.usecase.LedgerExpectedAddresses
import co.electriccoin.zcash.ui.common.usecase.VerifyLedgerAddressUseCase
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.screen.connecthw.HWWalletEnrollment
import co.electriccoin.zcash.ui.screen.connecthw.neworactive.HWNewOrActiveArgs
import co.electriccoin.zcash.ui.screen.connectledger.connected.LedgerConnectedArgs
import co.electriccoin.zcash.ui.screen.connectledger.handshake.LedgerHandshakeArgs
import co.electriccoin.zcash.ui.screen.error.NavigateToErrorUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The address check (MOB-3000) shows the addresses derived from the exported key, asks the device to
 * show its own, and hands the pairing on only after the device's OK and the user's "The Addresses
 * Match". Every other ending drops the pairing and stores nothing; Try again pairs again from a
 * fresh export.
 *
 * Every [LedgerException] subclass has an internal constructor in the SDK, so the tests stub
 * instances rather than building them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LedgerVerifyAddressVMTest {
    private val dispatcher = StandardTestDispatcher()

    private val pending = mockk<LedgerPendingPairing>(relaxed = true)

    private val addresses = LedgerExpectedAddresses(shielded = "u1expected", transparent = "t1expected")

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theCheckShowsTheDerivedAddressesAndWaitsForTheDeviceWithTheMatchButtonDisabled() =
        runTest(dispatcher) {
            val device = CompletableDeferred<Unit>()
            val verify = verifyUseCase { device.await() }
            val complete = mockk<CompleteLedgerPairingUseCase>(relaxed = true)
            val vm = vm(verify, complete)
            collect(vm)
            runCurrent()

            val state = vm.state.value
            assertEquals("u1expected", assertNotNull(state.address).text())
            assertEquals("t1expected", assertNotNull(state.transparentAddress).text())
            assertTrue(state.isWaitingForDevice)
            assertEquals(R.string.ledger_verify_confirm_cta, state.primaryButton.text.resourceId())
            assertFalse(state.primaryButton.isEnabled)
            assertEquals(R.string.ledger_verify_mismatch_cta, assertNotNull(state.secondaryButton).text.resourceId())
            coVerify(exactly = 1) { verify.showOnDevice(pending) }

            state.primaryButton.onClick()
            runCurrent()

            coVerify(exactly = 0) { complete.invoke() }
        }

    /**
     * A key not shaped as the Zcash app exports it (MOB-3003) fails the check as a mismatch: no
     * address is shown, the device is never asked, and nothing is stored.
     */
    @Test
    fun aKeyNotShapedAsTheAppExportsItOpensTheMismatchSheetAndStoresNothing() =
        runTest(dispatcher) {
            val navigationRouter = mockk<NavigationRouter>(relaxed = true)
            val complete = mockk<CompleteLedgerPairingUseCase>(relaxed = true)
            val verify = verifyUseCase()
            coEvery { verify.expectedAddresses(pending) } throws LedgerKeyNotFromDeviceException()
            val vm = vm(verify, complete, navigationRouter)
            collect(vm)
            runCurrent()

            val state = vm.state.value
            assertNull(state.address)
            assertNull(state.transparentAddress)
            val sheet = assertNotNull(state.errorSheet)
            assertEquals(R.string.ledger_verify_error_mismatch_title, sheet.title.resourceId())
            coVerify(exactly = 0) { verify.showOnDevice(any()) }
            state.primaryButton.onClick()
            runCurrent()

            coVerify(exactly = 0) { complete.invoke() }
            verify(exactly = 1) { navigationRouter.replace(LedgerHandshakeArgs) }
        }

    @Test
    fun theDevicesOkAloneStoresNothingAndTheMatchTapHandsANewAccountOnToTheBirthdayScreens() =
        runTest(dispatcher) {
            val navigationRouter = mockk<NavigationRouter>(relaxed = true)
            val complete =
                mockk<CompleteLedgerPairingUseCase> {
                    coEvery { this@mockk.invoke() } returns CompleteLedgerPairingResult.ReadyToImport
                }
            val vm = vm(verifyUseCase(), complete, navigationRouter)
            collect(vm)
            runCurrent()

            val state = vm.state.value
            assertFalse(state.isWaitingForDevice)
            assertTrue(state.primaryButton.isEnabled)
            coVerify(exactly = 0) { complete.invoke() }
            verify(exactly = 0) { navigationRouter.replace(*anyVararg()) }

            state.primaryButton.onClick()
            runCurrent()

            coVerify(exactly = 1) { complete.invoke() }
            verify(exactly = 1) { navigationRouter.replace(HWNewOrActiveArgs(HWWalletEnrollment.Ledger)) }
        }

    @Test
    fun theMatchTapForAnAccountTheWalletHoldsRebindsItAndGoesToConnected() =
        runTest(dispatcher) {
            val navigationRouter = mockk<NavigationRouter>(relaxed = true)
            val complete =
                mockk<CompleteLedgerPairingUseCase> {
                    coEvery { this@mockk.invoke() } returns CompleteLedgerPairingResult.Rebound(mockk(relaxed = true))
                }
            val vm = vm(verifyUseCase(), complete, navigationRouter)
            collect(vm)
            runCurrent()

            vm.state.value.primaryButton
                .onClick()
            runCurrent()

            verify(exactly = 1) { navigationRouter.replace(LedgerConnectedArgs) }
        }

    @Test
    fun aDeviceMismatchARejectionALostLinkOrTheTimeLimitOpensASheetAndImportsNothing() =
        runTest(dispatcher) {
            listOf(
                mockk<LedgerException.DeviceMismatch>(relaxed = true) to R.string.ledger_verify_error_mismatch_title,
                mockk<LedgerException.UserRejected>(relaxed = true) to R.string.ledger_verify_error_rejected_title,
                LedgerPairingTimedOutException() to R.string.ledger_error_disconnected_title,
            ).forEach { (failure, title) ->
                val navigationRouter = mockk<NavigationRouter>(relaxed = true)
                val complete = mockk<CompleteLedgerPairingUseCase>(relaxed = true)
                val verify = verifyUseCase { throw failure }
                val vm = vm(verify, complete, navigationRouter)
                collect(vm)
                runCurrent()

                val state = vm.state.value
                val sheet = assertNotNull(state.errorSheet, failure.toString())
                assertEquals(title, sheet.title.resourceId(), failure.toString())
                assertNull(state.secondaryButton)
                state.primaryButton.onClick()
                runCurrent()

                coVerify(exactly = 0) { complete.invoke() }
                verify { verify.discard() }
                verify(exactly = 1) { navigationRouter.replace(LedgerHandshakeArgs) }
            }
        }

    @Test
    fun aLostLinkReadsAsADisconnect() =
        runTest(dispatcher) {
            val complete = mockk<CompleteLedgerPairingUseCase>(relaxed = true)
            val vm = vm(verifyUseCase { throw mockk<LedgerException.Disconnected>(relaxed = true) }, complete)
            collect(vm)
            runCurrent()

            assertNotNull(vm.state.value.errorSheet)
            coVerify(exactly = 0) { complete.invoke() }
        }

    @Test
    fun theyDontMatchDropsThePairingAndOpensTheMismatchSheetEvenAfterTheDevicesOk() =
        runTest(dispatcher) {
            val navigationRouter = mockk<NavigationRouter>(relaxed = true)
            val complete = mockk<CompleteLedgerPairingUseCase>(relaxed = true)
            val verify = verifyUseCase()
            val vm = vm(verify, complete, navigationRouter)
            collect(vm)
            runCurrent()
            assertTrue(vm.state.value.primaryButton.isEnabled)

            assertNotNull(vm.state.value.secondaryButton).onClick()
            runCurrent()

            verify(exactly = 1) { verify.discard() }
            val sheet = assertNotNull(vm.state.value.errorSheet)
            assertEquals(R.string.ledger_verify_error_mismatch_title, sheet.title.resourceId())
            assertEquals(R.string.ledger_verify_error_mismatch_message, sheet.message.resourceId())
            coVerify(exactly = 0) { complete.invoke() }
        }

    @Test
    fun theyDontMatchWhileTheDeviceIsAskedStopsTheCheck() =
        runTest(dispatcher) {
            var isCancelled = false
            val verify =
                verifyUseCase {
                    try {
                        awaitCancellation()
                    } finally {
                        isCancelled = true
                    }
                }
            val vm = vm(verify)
            collect(vm)
            runCurrent()

            assertNotNull(vm.state.value.secondaryButton).onClick()
            runCurrent()

            assertTrue(isCancelled)
            verify(exactly = 1) { verify.discard() }
        }

    @Test
    fun backDropsThePairing() =
        runTest(dispatcher) {
            val navigationRouter = mockk<NavigationRouter>(relaxed = true)
            val complete = mockk<CompleteLedgerPairingUseCase>(relaxed = true)
            val verify = verifyUseCase()
            val vm = vm(verify, complete, navigationRouter)
            collect(vm)
            runCurrent()

            assertIs<BackNavigation.BackHandler>(vm.state.value.back).onBack()
            runCurrent()

            verify(exactly = 1) { verify.discard() }
            verify(exactly = 1) { navigationRouter.back() }
            coVerify(exactly = 0) { complete.invoke() }
        }

    @Test
    fun withNothingPendingTheFlowGoesBackToTheWalletRootWithoutTalkingToTheDevice() =
        runTest(dispatcher) {
            val navigationRouter = mockk<NavigationRouter>(relaxed = true)
            val verify =
                mockk<VerifyLedgerAddressUseCase>(relaxed = true) {
                    every { pending() } returns null
                }
            val vm = vm(verify, navigationRouter = navigationRouter)
            collect(vm)
            runCurrent()

            verify(exactly = 1) { navigationRouter.backToRoot() }
            coVerify(exactly = 0) { verify.showOnDevice(any()) }
        }

    private fun verifyUseCase(
        addresses: LedgerExpectedAddresses = this.addresses,
        onDevice: suspend () -> Unit = {},
    ) = mockk<VerifyLedgerAddressUseCase>(relaxed = true) {
        every { pending() } returns pending
        coEvery { expectedAddresses(pending) } returns addresses
        coEvery { showOnDevice(pending) } coAnswers { onDevice() }
    }

    private fun StringResource.resourceId(): Int = (this as StringResource.ByResource).resource

    private fun StringResource.text(): String = (this as StringResource.ByString).value

    private fun TestScope.collect(vm: LedgerVerifyAddressVM) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
    }

    private fun vm(
        verify: VerifyLedgerAddressUseCase,
        complete: CompleteLedgerPairingUseCase = mockk(relaxed = true),
        navigationRouter: NavigationRouter = mockk(relaxed = true),
    ) = LedgerVerifyAddressVM(
        application = mockk<Application>(relaxed = true),
        verifyLedgerAddress = verify,
        completeLedgerPairing = complete,
        navigateToError = mockk<NavigateToErrorUseCase>(relaxed = true),
        navigationRouter = navigationRouter,
    )
}
