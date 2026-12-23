package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.screen.send.model.AmountState
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rules for a PQ-only recipient (a unified address paid through a post-quantum ZIP 333 output): it is
 * transparent-like (no memo, no zero amount), needs at least the post-quantum dust threshold, and is refused from
 * hardware-wallet accounts.
 */
class TPQRecipientTest {
    @Test
    fun onlyHardwareWalletAccountsAreRefused() {
        assertNull(tpqRecipientRefusal(mockk<ZodlAccount>()))
        assertEquals(TPQRecipientRefusal.LEDGER, tpqRecipientRefusal(mockk<LedgerAccount>()))
        assertEquals(TPQRecipientRefusal.KEYSTONE, tpqRecipientRefusal(mockk<KeystoneAccount>()))
    }

    @Test
    fun theMinimumAppliesOnlyToATPQOnlyRecipient() {
        assertTrue(isBelowTPQMinimum(isTPQ = true, Zatoshi(0L)))
        assertTrue(isBelowTPQMinimum(isTPQ = true, Zatoshi(TPQ_MIN_ZATOSHI - 1)))
        assertFalse(isBelowTPQMinimum(isTPQ = true, Zatoshi(TPQ_MIN_ZATOSHI)))
        assertFalse(isBelowTPQMinimum(isTPQ = false, Zatoshi(1L)))
    }

    @Test
    fun aTPQOnlyRecipientIsTransparentLikeButAnOrdinaryUnifiedOneIsNot() {
        assertTrue(RecipientAddressState.new(ADDRESS, AddressType.Unified, isTPQ = true).isTransparentLike)
        assertFalse(RecipientAddressState.new(ADDRESS, AddressType.Unified).isTransparentLike)
    }

    @Test
    fun aZeroAmountToATPQOnlyRecipientIsInvalidButAnOrdinaryUnifiedOneAllowsIt() {
        val tpq = RecipientAddressState.new(ADDRESS, AddressType.Unified, isTPQ = true)
        val unified = RecipientAddressState.new(ADDRESS, AddressType.Unified)

        assertIs<AmountState.Invalid>(zeroAmountFor(tpq))
        assertIs<AmountState.Valid>(zeroAmountFor(unified))
    }

    @Test
    fun aTPQDestinationIsTransparentLike() =
        runTest {
            assertTrue(WalletAddress.TPQ.new(ADDRESS).isTransparentLike())
            assertTrue(WalletAddress.Transparent.new(ADDRESS).isTransparentLike())
            assertFalse(WalletAddress.Unified.new(ADDRESS).isTransparentLike())
            assertFalse(WalletAddress.Tex.new(ADDRESS).isTransparentLike())
        }

    @Test
    fun aTPQOnlyUnifiedAddressResolvesToATPQDestination() =
        runTest {
            val synchronizer =
                mockk<Synchronizer> {
                    coEvery { isTPQAddress(ADDRESS) } returns true
                    coEvery { isTPQAddress(OTHER) } returns false
                }

            assertIs<WalletAddress.TPQ>(synchronizer.walletAddressOf(ADDRESS, AddressType.Unified))
            assertIs<WalletAddress.Unified>(synchronizer.walletAddressOf(OTHER, AddressType.Unified))
            assertIs<WalletAddress.Sapling>(synchronizer.walletAddressOf(ADDRESS, AddressType.Shielded))
            assertIs<WalletAddress.Transparent>(synchronizer.walletAddressOf(ADDRESS, AddressType.Transparent))
            assertIs<WalletAddress.Tex>(synchronizer.walletAddressOf(ADDRESS, AddressType.Tex))
            assertNull(synchronizer.walletAddressOf(ADDRESS, AddressType.Invalid("bad")))
        }

    @Test
    fun eachRefusalHasItsOwnCopy() {
        assertEquals(R.string.send_error_ledgerPqAddress, TPQRecipientRefusal.LEDGER.errorMessage().resourceId())
        assertEquals(R.string.send_error_keystonePqAddress, TPQRecipientRefusal.KEYSTONE.errorMessage().resourceId())
    }

    @Test
    fun aRefusalGetsItsCopyHoweverDeeplyItIsWrapped() {
        TPQRecipientRefusal.entries.forEach { refusal ->
            val expected = refusal.errorMessage().resourceId()
            val refused = TPQRecipientRefusedException(refusal)

            assertEquals(expected, refused.recipientRefusalMessage(isTPQRecipient = false).resourceId())
            assertEquals(
                expected,
                TransactionProposalNotCreatedException(IllegalStateException(refused))
                    .recipientRefusalMessage(isTPQRecipient = true)
                    .resourceId()
            )
        }
    }

    @Test
    fun anInvalidAmountToATPQOnlyRecipientGetsTheMinimumAmount() {
        val message =
            assertIs<StringResource.ByResource>(invalidAmount().recipientRefusalMessage(isTPQRecipient = true))

        assertEquals(R.string.send_error_pqMinimumAmount, message.resource)
        assertEquals(
            Zatoshi(TPQ_MIN_ZATOSHI),
            assertIs<StringResource.ByZatoshi>(message.args.single()).zatoshi
        )
    }

    @Test
    fun anInvalidAmountToAnyOtherRecipientGetsTheGeneralInvalidAmountCopy() {
        assertEquals(
            R.string.send_error_invalidAmount,
            invalidAmount().recipientRefusalMessage(isTPQRecipient = false).resourceId()
        )
    }

    @Test
    fun anUnrelatedFailureGetsNoRecipientCopy() {
        assertNull(IllegalStateException("boom").recipientRefusalMessage(isTPQRecipient = true))
    }

    private fun invalidAmount() =
        TransactionProposalNotCreatedException(
            TransactionEncoderException.ProposalInvalidAmountException(RuntimeException("raw"))
        )

    private fun StringResource?.resourceId(): Int = assertIs<StringResource.ByResource>(this).resource

    private fun zeroAmountFor(recipient: RecipientAddressState) =
        AmountState.newFromZec(
            value = "0",
            fiatValue = "",
            isTransparentOrTextRecipient = recipient.isTransparentLike,
            exchangeRateState = ExchangeRateState.OptedOut
        )
}

private const val ADDRESS = "address"

private const val OTHER = "other"
