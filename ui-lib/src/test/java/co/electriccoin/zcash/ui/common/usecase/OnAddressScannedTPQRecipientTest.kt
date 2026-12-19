package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.recordCustomCommands
import co.electriccoin.zcash.ui.screen.scan.ScanArgs
import co.electriccoin.zcash.ui.screen.scan.ScanFlow
import co.electriccoin.zcash.ui.screen.send.Send
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A unified address scanned from home opens the send form typed as what it is paid to, so a PQ-only one reaches the
 * form as [cash.z.ecc.sdk.model.AddressType.TPQ] and gets the transparent rules there.
 */
class OnAddressScannedTPQRecipientTest {
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)
    private val commands = navigationRouter.recordCustomCommands { ScanArgs::class }
    private val wallet = mockk<Synchronizer>()
    private val useCase =
        OnAddressScannedUseCase(
            navigationRouter = navigationRouter,
            prefillSend = mockk(relaxed = true),
            rejectIfSelectedAccountCannotSpend =
                mockk<RejectIfSelectedAccountCannotSpendUseCase> { coEvery { this@mockk(any()) } returns false },
            synchronizerProvider = mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns wallet }
        )

    @Test
    fun aTPQOnlyAddressOpensTheSendFormAsTPQ() =
        runTest {
            coEvery { wallet.isTPQAddress(ADDRESS) } returns true

            useCase(ADDRESS, AddressType.Unified, ScanArgs(ScanFlow.HOMEPAGE))

            assertEquals(listOf(replaceWith(Send(ADDRESS, cash.z.ecc.sdk.model.AddressType.TPQ))), commands)
        }

    @Test
    fun anOrdinaryUnifiedAddressOpensTheSendFormAsUnified() =
        runTest {
            coEvery { wallet.isTPQAddress(ADDRESS) } returns false

            useCase(ADDRESS, AddressType.Unified, ScanArgs(ScanFlow.HOMEPAGE))

            assertEquals(listOf(replaceWith(Send(ADDRESS, cash.z.ecc.sdk.model.AddressType.UNIFIED))), commands)
        }

    private fun replaceWith(route: Any): NavigationCommand = NavigationCommand.Replace(listOf(route))
}

private const val ADDRESS = "utest1address"
