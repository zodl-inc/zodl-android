package co.electriccoin.zcash.ui.common.zns

import co.electriccoin.zcash.ui.common.datasource.SendTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A send to a ZNS name: the [name] the user typed and the resolved [address] the proposal pays. */
data class ZnsSendRecipient(
    val name: ZnsName,
    val address: String,
)

/** Why a send to a name was stopped right before it went out. Nothing was sent. */
data class ZnsSendStopped(
    val recipient: ZnsSendRecipient,
    val confirmation: ZnsConfirmation,
)

/**
 * Carries the name of a send to a ZNS name from the send form to review and to the check right before sending.
 * Held in memory only. The name is display information: the proposal itself only ever holds the resolved address.
 *
 * The name is bound to the one proposal the send form created for it, not to the address it paid. A later proposal
 * to the same address (a scanned QR code, a `zcash:` link, another send typed as an address) is a different object,
 * so it is never shown with the name or checked against it.
 */
class ZnsSendRecipientRepository {
    private class Binding(
        val recipient: ZnsSendRecipient,
        val proposal: TransactionProposal,
    )

    private val binding = MutableStateFlow<Binding?>(null)
    private val mutableStopped = MutableStateFlow<ZnsSendStopped?>(null)

    /** The last send to a name that was stopped, until the send form takes it. */
    val stopped: StateFlow<ZnsSendStopped?> = mutableStopped.asStateFlow()

    /** Binds [recipient] to [proposal], the proposal the send form created for it. */
    fun bind(
        recipient: ZnsSendRecipient,
        proposal: TransactionProposal
    ) = binding.update { Binding(recipient, proposal) }

    fun clear() = binding.update { null }

    /** Whether any proposal is bound to a name. Cheap: it reads no proposal. */
    val hasRecipient: Boolean
        get() = binding.value != null

    /**
     * The name [proposal] was created for, or null when it was not created by the send form from a name. Only the
     * very proposal the name was bound to counts, and only while it still pays the resolved address.
     */
    fun recipientFor(proposal: TransactionProposal): ZnsSendRecipient? =
        binding.value
            ?.takeIf { it.proposal === proposal }
            ?.recipient
            ?.takeIf { (proposal as? SendTransactionProposal)?.destination?.address == it.address }

    /** The name the review screen shows for [proposal], or null when it was not created from a name. */
    fun nameFor(proposal: TransactionProposal): ZnsName? = recipientFor(proposal)?.name

    fun reportStopped(stopped: ZnsSendStopped) {
        clear()
        mutableStopped.update { stopped }
    }

    /** Returns and forgets the last stopped send. */
    fun takeStopped(): ZnsSendStopped? = mutableStopped.getAndSetNull()

    private fun <T> MutableStateFlow<T?>.getAndSetNull(): T? {
        while (true) {
            val current = value
            if (compareAndSet(current, null)) return current
        }
    }
}
