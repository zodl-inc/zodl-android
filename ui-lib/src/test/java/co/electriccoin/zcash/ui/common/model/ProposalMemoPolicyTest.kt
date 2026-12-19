package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.type.AddressType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The one memo rule shared by the Send form and Max: no memo for a transparent-like recipient (transparent, TEX or
 * PQ-only), the text otherwise, and an empty text is no memo.
 */
class ProposalMemoPolicyTest {
    @Test
    fun aTransparentLikeRecipientGetsNoMemo() {
        assertNull(ProposalMemoPolicy.memoFor(isTransparentLikeRecipient = true, memoText = "hello"))
    }

    @Test
    fun anyOtherRecipientKeepsTheMemoText() {
        assertEquals("hello", ProposalMemoPolicy.memoFor(isTransparentLikeRecipient = false, memoText = "hello"))
    }

    @Test
    fun anEmptyTextIsNoMemo() {
        assertNull(ProposalMemoPolicy.memoFor(isTransparentLikeRecipient = false, memoText = ""))
        assertNull(ProposalMemoPolicy.memoFor(isTransparentLikeRecipient = true, memoText = ""))
    }

    @Test
    fun isTransparentOrTexCoversExactlyTransparentAndTex() {
        assertTrue(AddressType.Transparent.isTransparentOrTex)
        assertTrue(AddressType.Tex.isTransparentOrTex)
        assertFalse(AddressType.Unified.isTransparentOrTex)
        assertFalse(AddressType.Shielded.isTransparentOrTex)
        assertFalse(AddressType.Invalid().isTransparentOrTex)
        assertFalse((null as AddressType?).isTransparentOrTex)
    }

    @Test
    fun isTransparentLikeAddsTPQOnlyRecipientsToTransparentAndTex() {
        assertTrue(AddressType.Unified.isTransparentLike(isTPQ = true))
        assertTrue(AddressType.Transparent.isTransparentLike(isTPQ = false))
        assertTrue(AddressType.Tex.isTransparentLike(isTPQ = false))
        assertFalse(AddressType.Unified.isTransparentLike(isTPQ = false))
        assertFalse(AddressType.Shielded.isTransparentLike(isTPQ = false))
        assertFalse((null as AddressType?).isTransparentLike(isTPQ = false))
    }
}
