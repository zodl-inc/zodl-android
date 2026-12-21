package co.electriccoin.zcash.ui.screen.send

import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusal
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusedException
import co.electriccoin.zcash.ui.common.usecase.CreateProposalUseCase
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.screen.send.model.AmountState
import co.electriccoin.zcash.ui.screen.send.model.SendStage
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * A proposal refused because of its recipient lands on the failure stage with user copy instead of the raw developer
 * text, and the send's destination decides whether an invalid amount gets the PQ minimum. The copy itself is covered
 * by `TPQRecipientTest`. Runs under Robolectric because a failure is logged via `Twig`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SendViewModelRecipientRefusalTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aRefusedTPQOnlyRecipientShowsTheCopyOfItsRefusal() =
        runTest {
            val refused = TPQRecipientRefusedException(TPQRecipientRefusal.LEDGER)

            val failure = failureOf(TransactionProposalNotCreatedException(refused), tpqSend())

            assertEquals(R.string.send_error_ledgerPqAddress, failure.reason.byResource().resource)
        }

    @Test
    fun anInvalidAmountToATPQOnlyRecipientShowsTheMinimumAmount() =
        runTest {
            val failure = failureOf(TransactionProposalNotCreatedException(invalidAmount()), tpqSend())

            assertEquals(R.string.send_error_pqMinimumAmount, failure.reason.byResource().resource)
        }

    @Test
    fun anInvalidAmountToAnyOtherRecipientShowsTheGeneralInvalidAmountCopy() =
        runTest {
            val send = ZecSend(WalletAddress.Transparent.new(ADDRESS), Zatoshi(0L), Memo(""), null)

            val failure = failureOf(TransactionProposalNotCreatedException(invalidAmount()), send)

            assertEquals(R.string.send_error_invalidAmount, failure.reason.byResource().resource)
        }

    private fun invalidAmount() = TransactionEncoderException.ProposalInvalidAmountException(RuntimeException("raw"))

    private suspend fun tpqSend() = ZecSend(WalletAddress.TPQ.new(ADDRESS), Zatoshi(0L), Memo(""), null)

    private fun StringResource?.byResource(): StringResource.ByResource = assertIs<StringResource.ByResource>(this)

    private fun TestScope.failureOf(error: Exception, send: ZecSend): SendStage.SendFailure {
        val stages = mutableListOf<SendStage>()
        val vm =
            SendViewModel(
                args = Send(),
                exchangeRateRepository = mockk(relaxed = true),
                observeContactByAddress = mockk(relaxed = true),
                observeContactPicked = mockk(relaxed = true),
                createProposal =
                    mockk<CreateProposalUseCase> {
                        coEvery { this@mockk.invoke(any(), any()) } throws error
                    },
                observeWalletAccounts = mockk(relaxed = true),
                getSelectedWalletAccount = mockk(relaxed = true),
                getMaxSendAmount = mockk(relaxed = true),
                navigateToSelectRecipient = mockk(relaxed = true),
                navigationRouter = mockk<NavigationRouter>(relaxed = true),
                signerCapabilitiesProvider = mockk(relaxed = true),
            )

        vm.onCreateZecSendClick(send, mockk<AmountState>(relaxed = true)) { stages += it }
        runCurrent()
        return assertIs<SendStage.SendFailure>(stages.single())
    }
}

private const val ADDRESS = "address"
