package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.BlockHeight
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.TransactionRecipient
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A payment never shows the wallet's own address as its recipient while its details have not arrived. */
class TransactionRepositoryDisplayRecipientTest {
    private val accountUuid = AccountUuid.new(ByteArray(16) { it.toByte() })
    private val internal = TransactionRecipient(addressValue = "internal-address", accountUuid = accountUuid)
    private val internalWithoutAddress = TransactionRecipient(addressValue = null, accountUuid = accountUuid)
    private val external = TransactionRecipient(addressValue = "external-address", accountUuid = null)

    private fun overview(
        isMined: Boolean,
        hasRaw: Boolean
    ) = mockk<TransactionOverview> {
        every { minedHeight } returns if (isMined) BlockHeight.new(1_000_000) else null
        every { raw } returns if (hasRaw) FirstClassByteArray(byteArrayOf(1)) else null
    }

    private suspend fun recipientOf(
        transaction: TransactionOverview,
        vararg recipients: TransactionRecipient
    ) = displayRecipient(transaction, recipients.toList()) { uuid -> "own-address".takeIf { uuid == accountUuid } }

    @Test
    fun missingDetailsWithOnlyInternalOutputsHaveNoRecipient() =
        runTest {
            val transaction = overview(isMined = true, hasRaw = false)

            assertNull(recipientOf(transaction, internal))
            assertNull(recipientOf(transaction, internalWithoutAddress))
            assertNull(recipientOf(transaction))
        }

    @Test
    fun missingDetailsWithAnExternalOutputShowIt() =
        runTest {
            val transaction = overview(isMined = true, hasRaw = false)

            assertEquals("external-address", recipientOf(transaction, internal, external))
        }

    @Test
    fun aTransferWithinTheWalletWithDetailsShowsTheInternalAddress() =
        runTest {
            val transaction = overview(isMined = true, hasRaw = true)

            assertEquals("internal-address", recipientOf(transaction, internal))
            assertEquals("own-address", recipientOf(transaction, internalWithoutAddress))
        }

    @Test
    fun anUnminedTransferWithinTheWalletShowsTheInternalAddress() =
        runTest {
            val transaction = overview(isMined = false, hasRaw = false)

            assertEquals("internal-address", recipientOf(transaction, internal))
            assertEquals("own-address", recipientOf(transaction, internalWithoutAddress))
        }
}
