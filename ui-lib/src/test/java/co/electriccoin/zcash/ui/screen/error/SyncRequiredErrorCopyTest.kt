package co.electriccoin.zcash.ui.screen.error

import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.design.util.StringResource
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A proposal the SDK cannot build until the wallet has synced further (a PQ move while the spendable transparent value
 * is unknown) asks the user to wait for the sync and try again, instead of the generic title plus a stack trace.
 */
class SyncRequiredErrorCopyTest {
    @Test
    fun theErrorDialogAsksToWaitForTheSync() {
        val exception = TransactionEncoderException.ProposalSyncRequiredException(RuntimeException("unknown balance"))

        val state =
            ErrorVM(
                args = ErrorArgs.General(exception),
                navigateToErrorBottom = mockk(relaxed = true),
                navigationRouter = mockk<NavigationRouter>(relaxed = true),
                sendEmailUseCase = mockk(relaxed = true),
                viewOnlyContent = mockk(relaxed = true),
            ).state.value

        assertEquals(R.string.smartBanner_help_sync_title, state.title.resourceId())
        assertEquals(R.string.error_syncRequired_message, state.message.resourceId())
    }

    private fun StringResource.resourceId(): Int = (this as StringResource.ByResource).resource
}
