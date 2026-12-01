package co.electriccoin.zcash.ui.screen.error

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.SwapProposalStaleException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.design.util.StringResource
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A swap deposit stopped because its quote expired or is no longer the one selected only asks for a new quote, so
 * the error dialog shows the quote-unavailable copy rather than the generic title plus a stack trace.
 */
class SwapErrorCopyTest {
    @Test
    fun anExpiredQuoteShowsTheQuoteUnavailableCopy() =
        assertQuoteUnavailableCopy(SwapQuoteExpiredException(SwapMode.EXACT_INPUT), R.string.swap_quoteUnavailableSwap)

    @Test
    fun aStaleProposalShowsTheQuoteUnavailableCopy() =
        assertQuoteUnavailableCopy(SwapProposalStaleException(SwapMode.EXACT_INPUT), R.string.swap_quoteUnavailableSwap)

    /** A payment's quote is an exact output: its failure names a payment, not a swap. */
    @Test
    fun anExpiredPaymentQuoteShowsThePaymentCopy() =
        assertQuoteUnavailableCopy(SwapQuoteExpiredException(SwapMode.EXACT_OUTPUT), R.string.swap_quoteUnavailable)

    @Test
    fun aStalePaymentProposalShowsThePaymentCopy() =
        assertQuoteUnavailableCopy(SwapProposalStaleException(SwapMode.EXACT_OUTPUT), R.string.swap_quoteUnavailable)

    private fun assertQuoteUnavailableCopy(exception: Exception, message: Int) {
        val vm =
            ErrorVM(
                args = ErrorArgs.General(exception),
                navigateToErrorBottom = mockk(relaxed = true),
                navigationRouter = mockk<NavigationRouter>(relaxed = true),
                sendEmailUseCase = mockk(relaxed = true),
                viewOnlyContent = mockk(relaxed = true),
            )

        assertEquals(
            R.string.swapAndPay_quoteUnavailable,
            vm.state.value.title
                .resourceId()
        )
        assertEquals(
            message,
            vm.state.value.message
                .resourceId()
        )
    }

    private fun StringResource.resourceId(): Int = (this as StringResource.ByResource).resource
}
