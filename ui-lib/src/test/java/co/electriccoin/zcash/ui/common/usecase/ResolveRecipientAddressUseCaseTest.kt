package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The send form resolves a recipient once: its address type, and for a unified address whether it is PQ-only. The
 * SDK still calls a PQ-only address unified, so only the extra check tells the two apart.
 */
class ResolveRecipientAddressUseCaseTest {
    private val wallet = mockk<Synchronizer>()
    private val useCase =
        ResolveRecipientAddressUseCase(
            mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns wallet }
        )

    @Test
    fun aTPQOnlyUnifiedAddressIsResolvedAsTPQ() =
        runTest {
            coEvery { wallet.validateAddress(TPQ) } returns AddressType.Unified
            coEvery { wallet.isTPQAddress(TPQ) } returns true

            assertEquals(RecipientAddressState(TPQ, AddressType.Unified, isTPQ = true), useCase(TPQ))
        }

    @Test
    fun anOrdinaryUnifiedAddressIsNotTPQ() =
        runTest {
            coEvery { wallet.validateAddress(UA) } returns AddressType.Unified
            coEvery { wallet.isTPQAddress(UA) } returns false

            assertEquals(RecipientAddressState(UA, AddressType.Unified, isTPQ = false), useCase(UA))
        }

    @Test
    fun anAddressThatIsNotUnifiedIsNeverCheckedForTPQ() =
        runTest {
            coEvery { wallet.validateAddress(T_ADDRESS) } returns AddressType.Transparent

            assertEquals(RecipientAddressState(T_ADDRESS, AddressType.Transparent), useCase(T_ADDRESS))
            coVerify(exactly = 0) { wallet.isTPQAddress(any()) }
        }
}

private const val TPQ = "utest1pq"
private const val UA = "utest1ordinary"
private const val T_ADDRESS = "tmaddress"
