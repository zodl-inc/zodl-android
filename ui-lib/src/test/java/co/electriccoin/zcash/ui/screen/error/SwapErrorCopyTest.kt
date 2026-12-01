package co.electriccoin.zcash.ui.screen.error

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.SwapProposalStaleException
import co.electriccoin.zcash.ui.common.datasource.SwapQuoteExpiredException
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
    fun anExpiredQuoteShowsTheQuoteUnavailableCopy() = assertQuoteUnavailableCopy(SwapQuoteExpiredException())

    @Test
    fun aStaleProposalShowsTheQuoteUnavailableCopy() = assertQuoteUnavailableCopy(SwapProposalStaleException())

    private fun assertQuoteUnavailableCopy(exception: Exception) {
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
            R.string.swap_quoteUnavailableSwap,
            vm.state.value.message
                .resourceId()
        )
    }

    private fun StringResource.resourceId(): Int = (this as StringResource.ByResource).resource
}
