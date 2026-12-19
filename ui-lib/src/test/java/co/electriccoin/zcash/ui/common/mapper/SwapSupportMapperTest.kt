package co.electriccoin.zcash.ui.common.mapper

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.FakeSwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.usecase.SwapQuoteStatusData
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Contact support hands on the key the swap is looked up by, so a Maya swap, whose deposit address every Maya swap
 * shares, is reported by its deposit transaction while a NEAR swap keeps its own deposit address. An expired Maya
 * swap gets copy of its own: Maya has no 24-hour quote window.
 */
class SwapSupportMapperTest {
    private val mapper = SwapSupportMapper()

    @Test
    fun contactSupportForAMayaSwapPassesItsDepositTransaction() {
        assertEquals("mayatx", supportKey(swap(metadata(provider = "maya", depositTxId = "mayatx"))))
    }

    @Test
    fun contactSupportForANearSwapPassesItsDepositAddress() {
        assertEquals("t1near", supportKey(swap(metadata(provider = "near", depositAddress = "t1near"))))
    }

    @Test
    fun anExpiredMayaSwapSaysTheDepositWasNotSeen() {
        assertEquals(
            R.string.swapAndPay_expiredMsg_unseenDeposit,
            expiredMessage(swap(metadata(provider = "maya", depositTxId = "mayatx")))
        )
    }

    /** An expired Maya swap whose deposit the provider reported was seen, so it keeps the general copy, as on iOS. */
    @Test
    fun anExpiredMayaSwapWithAReportedDepositKeepsTheGeneralCopy() {
        assertEquals(
            R.string.swapAndPay_expiredMsg,
            expiredMessage(
                swap(metadata(provider = "maya", depositTxId = "mayatx"), depositedAmount = BigDecimal("0.1"))
            )
        )
    }

    @Test
    fun anExpiredNearSwapKeepsTheValidityWindowCopy() {
        assertEquals(
            R.string.swapAndPay_expiredMsg,
            expiredMessage(swap(metadata(provider = "near", depositAddress = "t1near")))
        )
    }

    /**
     * An expired Maya swap shown from its saved status alone, never looked up again, has no reported deposit: it
     * gets the unseen-deposit copy, and still offers support with its deposit transaction.
     */
    @Test
    fun aSavedExpiredMayaSwapThatWasNotLookedUpSaysTheDepositWasNotSeen() {
        val swap =
            SwapQuoteStatusData(
                isLoading = false,
                metadata = metadata(provider = "maya", depositTxId = "mayatx"),
                savedStatus = SwapStatus.EXPIRED
            )

        assertEquals(R.string.swapAndPay_expiredMsg_unseenDeposit, expiredMessage(swap))
        assertEquals("mayatx", supportKey(swap))
    }

    /** Flashnet, the other memo-deposit provider, tells an unseen deposit from a seen one the same way. */
    @Test
    fun anExpiredFlashnetSwapTellsAnUnseenDepositFromASeenOne() {
        val metadata = metadata(provider = "flashnet", depositTxId = "flashnettx")

        assertEquals(R.string.swapAndPay_expiredMsg_unseenDeposit, expiredMessage(swap(metadata)))
        assertEquals(
            R.string.swapAndPay_expiredMsg,
            expiredMessage(swap(metadata, depositedAmount = BigDecimal("0.1")))
        )
    }

    /** NEAR keeps its validity-window copy whether a deposit was reported or not. */
    @Test
    fun anExpiredNearSwapWithAReportedDepositKeepsTheValidityWindowCopy() {
        assertEquals(
            R.string.swapAndPay_expiredMsg,
            expiredMessage(
                swap(metadata(provider = "near", depositAddress = "t1near"), depositedAmount = BigDecimal("0.1"))
            )
        )
    }

    /** Both expired Maya branches offer support, keyed by the deposit transaction. */
    @Test
    fun bothExpiredMayaBranchesOfferSupportByTheDepositTransaction() {
        val metadata = metadata(provider = "maya", depositTxId = "mayatx")

        assertEquals("mayatx", supportKey(swap(metadata)))
        assertEquals("mayatx", supportKey(swap(metadata, depositedAmount = BigDecimal("0.1"))))
    }

    private fun supportKey(swap: SwapQuoteStatusData): String? {
        var clicked: String? = null
        assertNotNull(mapper.getButton(swap) { clicked = it }).onClick()
        return clicked
    }

    private fun expiredMessage(swap: SwapQuoteStatusData): Int {
        val text = assertNotNull(mapper.getMessage(swap)).text
        return (text as StyledStringResource.ByResource).resource
    }

    private fun swap(metadata: TransactionSwapMetadata, depositedAmount: BigDecimal? = null) =
        SwapQuoteStatusData(
            status =
                FakeSwapQuoteStatus(
                    status = SwapStatus.EXPIRED,
                    depositAddress = DynamicSwapAddress(metadata.depositAddress),
                    depositedAmountFormatted = depositedAmount
                ),
            isLoading = false,
            metadata = metadata
        )

    private fun metadata(
        provider: String,
        depositAddress: String = "u1mayavault",
        depositTxId: String? = null,
    ) = TransactionSwapMetadata(
        depositAddress = depositAddress,
        provider = provider,
        totalFees = Zatoshi(0),
        totalFeesUsd = BigDecimal.ZERO,
        lastUpdated = Instant.ofEpochSecond(1_700_000_000),
        origin = SwapAssetTestFixture.zecSimpleAsset(),
        destination = SwapAssetTestFixture.simpleAsset(),
        mode = SwapMode.EXACT_INPUT,
        status = SwapStatus.EXPIRED,
        amountOutFormatted = BigDecimal.ONE,
        depositTxId = depositTxId,
    )
}
