package co.electriccoin.zcash.ui.common.usecase

import android.content.Context
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import cash.z.ecc.android.sdk.model.fromZecString
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.TransactionProposalNotCreatedException
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.walletAddressOf
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.BiometricRepository
import co.electriccoin.zcash.ui.common.repository.BiometricRequest
import co.electriccoin.zcash.ui.common.repository.BiometricsCancelledException
import co.electriccoin.zcash.ui.common.repository.BiometricsFailureException
import co.electriccoin.zcash.ui.common.repository.ZashiProposalRepository
import co.electriccoin.zcash.ui.design.util.getPreferredLocale
import co.electriccoin.zcash.ui.design.util.stringRes
import com.flexa.core.Flexa
import com.flexa.core.shared.Transaction
import com.flexa.spend.buildSpend

class CreateFlexaTransactionUseCase(
    private val synchronizerProvider: SynchronizerProvider,
    private val zashiProposalRepository: ZashiProposalRepository,
    private val biometricRepository: BiometricRepository,
    private val context: Context,
) {
    suspend operator fun invoke(transaction: Result<Transaction>) {
        try {
            biometricRepository.requestBiometrics(
                BiometricRequest(message = stringRes(R.string.integrations_flexa_biometric_message))
            )
            zashiProposalRepository.createProposal(getZecSend(transaction.getOrNull()))

            zashiProposalRepository.submit().flexaTransactionSignatureOrNull()?.let { txSignature ->
                Flexa
                    .buildSpend()
                    .transactionSent(
                        commerceSessionId = transaction.getOrNull()?.commerceSessionId.orEmpty(),
                        txSignature = txSignature
                    )
            }
        } catch (_: BiometricsFailureException) {
            // do nothing
        } catch (_: BiometricsCancelledException) {
            // do nothing
        } catch (_: IllegalStateException) {
            // do nothing
        } catch (_: TransactionProposalNotCreatedException) {
            // do nothing
        } catch (_: Exception) {
            // do nothing
        }
    }

    private suspend fun getZecSend(transaction: Transaction?): ZecSend {
        requireNotNull(transaction)
        val locale = context.resources.configuration.getPreferredLocale()
        val address = transaction.destinationAddress.split(":").last()
        return ZecSend(
            destination =
                synchronizerProvider.getSynchronizer().walletAddressOf(address)
                    ?: WalletAddress.Unified.new(address),
            amount =
                Zatoshi.fromZecString(transaction.amount, locale)
                    ?: throw NullPointerException("TX amount is null"),
            memo = Memo(""),
            proposal = null
        )
    }
}

/**
 * The transaction signature Flexa should be told about, or null when the payment must surface as a
 * failure instead. A [SubmitResult.GrpcFailure] (timeout or gRPC-level rejection) is resubmittable
 * precisely because the transaction was likely broadcast, so it reports as sent just like a success;
 * otherwise a paid commerce session would hang even though the network may already have the
 * transaction. A missing tx id reports nothing, so a session is never completed without a real
 * transaction signature.
 */
internal fun SubmitResult.flexaTransactionSignatureOrNull(): String? =
    when (this) {
        is SubmitResult.Success,
        is SubmitResult.GrpcFailure -> txIds.firstOrNull()

        is SubmitResult.Failure,
        is SubmitResult.Partial,
        is SubmitResult.Error -> null
    }
