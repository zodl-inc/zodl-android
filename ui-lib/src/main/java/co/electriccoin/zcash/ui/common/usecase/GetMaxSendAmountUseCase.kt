package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.BlockHeight
import cash.z.ecc.android.sdk.model.MemoContent
import cash.z.ecc.android.sdk.model.MemoException
import cash.z.ecc.android.sdk.model.RecipientAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip317
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.InsufficientFundsException
import co.electriccoin.zcash.ui.common.datasource.MaxSendAmount
import co.electriccoin.zcash.ui.common.datasource.MaxSendAmountDataSource
import co.electriccoin.zcash.ui.common.datasource.MaxSendAmountFailure
import co.electriccoin.zcash.ui.common.datasource.MaxSendAmountUnavailableException
import co.electriccoin.zcash.ui.common.model.ProposalMemoPolicy
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.isTransparentLike
import co.electriccoin.zcash.ui.common.provider.SignerCapabilitiesProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import kotlinx.coroutines.CancellationException

/**
 * Where a max amount is sent to.
 */
sealed interface MaxSendTarget {
    /**
     * An external recipient, with the memo text currently typed for it. A PQ-only recipient ([isTPQ]) is
     * priced without the memo, as it cannot receive one.
     */
    data class Recipient(
        val address: String,
        val type: AddressType,
        val memoText: String,
        val isTPQ: Boolean
    ) : MaxSendTarget

    /**
     * The selected account's own transparent receiver (Swap and Pay deposit there). Two ZIP-317 marginal fees
     * ([Zip317.marginalFee]) are kept back from the result as a buffer: the deposit proposal is built after the quote
     * for the address the provider returns, which can cost more than a transparent one. A Sapling-only deposit adds one
     * action over the transparent price and a TEX deposit two, so two marginal fees cover every shape.
     */
    data object OwnTransparentReceiver : MaxSendTarget

    /**
     * No recipient has been entered yet. The amount is priced for the selected account's own unified address, with no
     * memo and no buffer, so it is only a preview: the fee depends on the recipient's pool (a transparent, Sapling or
     * TEX recipient costs more than an Orchard one), and the caller must request it again with [Recipient] as soon
     * as a valid address is entered.
     */
    data object NoRecipientYet : MaxSendTarget
}

/**
 * The single access point of the ZIP-317 marginal fee, so tests can replace it and the SDK accessor can change
 * in one place.
 */
fun interface MarginalFeeProvider {
    suspend fun get(): Zatoshi
}

/**
 * Reads the fee from the SDK, which loads it off the main thread on first use. Since ZIP 2009 the fee depends on the
 * height the transaction is mined at, so it is asked for the block after the chain tip. While no height is known yet,
 * the first block of Sapling gives the higher fee from before ZIP 2009, which keeps back more than needed.
 */
class SdkMarginalFeeProvider(
    private val synchronizerProvider: SynchronizerProvider,
) : MarginalFeeProvider {
    override suspend fun get(): Zatoshi {
        val synchronizer = synchronizerProvider.getSynchronizer()
        val tip = synchronizer.latestHeight ?: synchronizer.networkHeight.value
        val target = tip?.let { BlockHeight.new(it.value + 1) } ?: synchronizer.network.saplingActivationHeight
        return Zip317.marginalFee(synchronizer.network, target)
    }
}

class GetMaxSendAmountUseCase(
    private val accountDataSource: AccountDataSource,
    private val maxSendAmountDataSource: MaxSendAmountDataSource,
    private val synchronizerProvider: SynchronizerProvider,
    private val marginalFeeProvider: MarginalFeeProvider,
    private val signerCapabilitiesProvider: SignerCapabilitiesProvider,
) {
    /**
     * @throws InsufficientFundsException if nothing is left to send
     * @throws MaxSendAmountUnavailableException if the max amount cannot be determined
     */
    @Suppress("TooGenericExceptionCaught")
    suspend operator fun invoke(target: MaxSendTarget): MaxSendAmount =
        try {
            val account = accountDataSource.getSelectedAccount()
            val recipient = recipientFor(target, account)
            val memo = memoFor(target)
            maxSendAmountDataSource
                .proposeMaxSendAmount(
                    account = account,
                    recipient = recipient,
                    memo = memo,
                    sizeBound = signerCapabilitiesProvider.forAccount(account).sizeBound
                ).withBuffer(target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MaxSendAmountUnavailableException) {
            Twig.error { "Max amount unavailable: ${e::class.simpleName} (${e.reason})" }
            throw e
        } catch (e: InsufficientFundsException) {
            Twig.error { "Max amount unavailable: ${e::class.simpleName}" }
            throw e
        } catch (e: Exception) {
            Twig.error { "Max amount unavailable: ${e::class.simpleName}" }
            throw MaxSendAmountUnavailableException(MaxSendAmountFailure.OTHER, e)
        }

    private suspend fun recipientFor(target: MaxSendTarget, account: WalletAccount): RecipientAddress {
        val encoding =
            when (target) {
                is MaxSendTarget.Recipient -> target.address
                MaxSendTarget.OwnTransparentReceiver -> account.transparentAddress
                MaxSendTarget.NoRecipientYet -> account.unifiedAddress
            }
        return try {
            RecipientAddress.new(encoding, synchronizerProvider.getSynchronizer().network)
        } catch (e: IllegalArgumentException) {
            throw MaxSendAmountUnavailableException(MaxSendAmountFailure.INVALID_RECIPIENT, e)
        }
    }

    private fun memoFor(target: MaxSendTarget): MemoContent? =
        when (target) {
            is MaxSendTarget.Recipient -> {
                try {
                    ProposalMemoPolicy
                        .memoFor(target.type.isTransparentLike(target.isTPQ), target.memoText)
                        ?.let { MemoContent.fromString(it) }
                } catch (e: MemoException) {
                    // a memo over 512 bytes is the recipient's data being wrong, not an unknown failure
                    throw MaxSendAmountUnavailableException(MaxSendAmountFailure.INVALID_RECIPIENT, e)
                }
            }

            MaxSendTarget.OwnTransparentReceiver,
            MaxSendTarget.NoRecipientYet -> {
                null
            }
        }

    private suspend fun MaxSendAmount.withBuffer(target: MaxSendTarget): MaxSendAmount {
        val buffer =
            when (target) {
                is MaxSendTarget.Recipient,
                MaxSendTarget.NoRecipientYet -> {
                    Zatoshi(0)
                }

                MaxSendTarget.OwnTransparentReceiver -> {
                    Zatoshi(marginalFeeProvider.get().value * OWN_RECEIVER_BUFFER_FEES)
                }
            }
        if (amount.value <= buffer.value) throw InsufficientFundsException()
        return copy(amount = Zatoshi(amount.value - buffer.value), buffer = buffer)
    }
}

/** How many marginal fees Swap and Pay Max keep back for a deposit that costs more than the priced one. */
private const val OWN_RECEIVER_BUFFER_FEES = 2
