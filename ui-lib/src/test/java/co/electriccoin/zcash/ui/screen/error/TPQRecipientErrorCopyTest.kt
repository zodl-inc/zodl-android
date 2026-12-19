package co.electriccoin.zcash.ui.screen.error

import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusal
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusedException
import co.electriccoin.zcash.ui.design.util.StringResource
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A swap deposit or a scanned payment request refused because of its recipient reaches the error dialog, which shows
 * the refusal's copy instead of the generic title plus a stack trace, however the proposal layers wrapped it.
 */
class TPQRecipientErrorCopyTest {
    @Test
    fun theErrorDialogShowsTheCopyOfARefusedTPQOnlyRecipient() {
        val exception = TransactionProposalNotCreatedException(TPQRecipientRefusedException(TPQRecipientRefusal.LEDGER))

        val state = vm(exception).state.value

        assertEquals(R.string.error_general_title, state.title.resourceId())
        assertEquals(R.string.send_error_ledgerPqAddress, state.message.resourceId())
    }

    @Test
    fun theErrorDialogShowsTheInvalidAmountCopyForAnAmountTheSdkRefused() {
        val invalidAmount = TransactionEncoderException.ProposalInvalidAmountException(RuntimeException("raw"))

        val state = vm(TransactionProposalNotCreatedException(invalidAmount)).state.value

        assertEquals(R.string.send_error_invalidAmount, state.message.resourceId())
    }

    private fun vm(exception: Exception) =
        ErrorVM(
            args = ErrorArgs.General(exception),
            navigateToErrorBottom = mockk(relaxed = true),
            navigationRouter = mockk<NavigationRouter>(relaxed = true),
            sendEmailUseCase = mockk(relaxed = true),
            viewOnlyContent = mockk(relaxed = true),
        )

    private fun StringResource.resourceId(): Int = (this as StringResource.ByResource).resource
}
