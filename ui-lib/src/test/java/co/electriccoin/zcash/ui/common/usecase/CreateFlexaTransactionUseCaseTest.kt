package co.electriccoin.zcash.ui.common.usecase

import android.content.Context
import android.content.res.Configuration
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusal
import co.electriccoin.zcash.ui.common.model.TPQRecipientRefusedException
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.design.util.getPreferredLocale
import com.flexa.core.shared.Transaction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Flexa is told a transaction was sent only when the submission produced a real tx id and the
 * outcome means the transaction is on (or likely on) the network: a full success, or a resubmittable
 * GrpcFailure (timeout / gRPC-level rejection). Hard failures, partial sends, and missing tx ids
 * must surface as a failure instead so a paid commerce session is never completed incorrectly.
 */
class CreateFlexaTransactionUseCaseTest {
    @Test
    fun successReportsFirstTxId() {
        assertEquals("tx-success", SubmitResult.Success(txIds = listOf("tx-success")).flexaTransactionSignatureOrNull())
    }

    @Test
    fun grpcFailureReportsFirstTxId() {
        assertEquals(
            "tx-grpc",
            SubmitResult
                .GrpcFailure(
                    txIds = listOf("tx-grpc"),
                    reason = SubmitResult.GrpcFailure.Reason.TIMEOUT
                ).flexaTransactionSignatureOrNull()
        )
    }

    @Test
    fun grpcFailureWithoutTxIdReportsNothing() {
        assertNull(SubmitResult.GrpcFailure(txIds = emptyList()).flexaTransactionSignatureOrNull())
    }

    @Test
    fun partialReportsNothing() {
        assertNull(
            SubmitResult
                .Partial(txIds = listOf("tx-partial"), statuses = listOf("success", "notAttempted"))
                .flexaTransactionSignatureOrNull()
        )
    }

    @Test
    fun failureReportsNothing() {
        assertNull(
            SubmitResult
                .Failure(txIds = listOf("tx-failure"), code = 18, description = "rejected")
                .flexaTransactionSignatureOrNull()
        )
    }

    @Test
    fun errorReportsNothing() {
        assertNull(SubmitResult.Error(cause = RuntimeException("boom")).flexaTransactionSignatureOrNull())
    }

    /**
     * A Flexa payment to a PQ-only address reaches the proposal typed as [WalletAddress.TPQ], so the data
     * source refuses it on mainnet and for a hardware wallet; the refusal ends the payment without a submission.
     */
    @Test
    fun aTPQOnlyFlexaDestinationIsProposedAsTPQAndItsRefusalSubmitsNothing() =
        runBlocking {
            mockkStatic(LOCALE_EXT)
            try {
                every { any<Configuration>().getPreferredLocale() } returns Locale.US
                val synchronizer =
                    mockk<Synchronizer> {
                        coEvery { validateAddress(TPQ_ADDRESS) } returns AddressType.Unified
                        coEvery { isTPQAddress(TPQ_ADDRESS) } returns true
                    }
                val send = slot<ZecSend>()
                val proposals =
                    mockk<ZashiProposalRepository> {
                        coEvery { createProposal(capture(send)) } throws
                            TransactionProposalNotCreatedException(
                                TPQRecipientRefusedException(TPQRecipientRefusal.LEDGER)
                            )
                    }
                val transaction =
                    mockk<Transaction> {
                        every { destinationAddress } returns "zcash:$TPQ_ADDRESS"
                        every { amount } returns "0.5"
                    }

                CreateFlexaTransactionUseCase(
                    synchronizerProvider =
                        mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns synchronizer },
                    zashiProposalRepository = proposals,
                    biometricRepository = mockk(relaxed = true),
                    context = mockk<Context> { every { resources.configuration } returns mockk() },
                ).invoke(Result.success(transaction))

                assertIs<WalletAddress.TPQ>(send.captured.destination)
                assertEquals(TPQ_ADDRESS, send.captured.destination.address)
                coVerify(exactly = 0) { proposals.submit(any()) }
            } finally {
                unmockkStatic(LOCALE_EXT)
            }
        }
}

private const val TPQ_ADDRESS = "u1pqonly"

private const val LOCALE_EXT = "co.electriccoin.zcash.ui.design.util.LocaleExtKt"
