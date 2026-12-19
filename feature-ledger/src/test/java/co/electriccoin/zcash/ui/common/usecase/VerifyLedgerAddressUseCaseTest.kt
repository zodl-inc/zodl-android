package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.exception.LedgerException
import cash.z.ecc.android.sdk.model.UnifiedFullViewingKey
import co.electriccoin.zcash.ui.common.datasource.LedgerDeviceDataSource
import co.electriccoin.zcash.ui.common.model.LedgerKeyNotFromDeviceException
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairing
import co.electriccoin.zcash.ui.common.repository.LedgerPendingPairingRepositoryImpl
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * MOB-3003: the addresses the user compares come only from a key shaped as the Zcash app exports
 * it, an Orchard item and a P2PKH item. Any other shape ends the pairing with nothing stored.
 */
class VerifyLedgerAddressUseCaseTest {
    private val ufvk = UnifiedFullViewingKey("uviewtest1key")
    private val pending =
        mockk<LedgerPendingPairing>(relaxed = true) {
            every { pairing.ufvk } returns ufvk
        }
    private val repository = LedgerPendingPairingRepositoryImpl().apply { set(pending) }
    private val dataSource = mockk<LedgerDeviceDataSource>(relaxed = true)
    private val useCase = VerifyLedgerAddressUseCase(dataSource, repository)

    @Test
    fun bothAddressesComeFromTheExportedKey() =
        runTest {
            coEvery { dataSource.expectedAddress(ufvk) } returns "u1expected"
            coEvery { dataSource.expectedTransparentAddress(ufvk) } returns "t1expected"

            assertEquals(LedgerExpectedAddresses("u1expected", "t1expected"), useCase.expectedAddresses(pending))
            assertSame(pending, repository.get())
        }

    @Test
    fun aKeyNotShapedAsTheAppExportsItDropsThePairingAndAsksNoDevice() =
        runTest {
            val refused = mockk<LedgerException.InvalidInput>(relaxed = true)
            coEvery { dataSource.expectedAddress(ufvk) } returns "u1expected"
            coEvery { dataSource.expectedTransparentAddress(ufvk) } throws refused

            val failure = assertFailsWith<LedgerKeyNotFromDeviceException> { useCase.expectedAddresses(pending) }

            assertSame(refused, failure.cause)
            assertNull(repository.get())
            assertNull(useCase.pending())
            coVerify(exactly = 0) { dataSource.displayAddress(any(), any()) }
        }
}
