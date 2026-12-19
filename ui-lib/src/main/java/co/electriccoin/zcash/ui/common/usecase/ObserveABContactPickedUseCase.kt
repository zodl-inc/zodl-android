package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.repository.EnhancedABContact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch

class ObserveABContactPickedUseCase(
    private val resolveRecipientAddress: ResolveRecipientAddressUseCase,
) {
    private val bus = MutableSharedFlow<String>()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke() =
        bus.mapLatest { resolveRecipientAddress(it) }

    fun onContactPicked(contact: EnhancedABContact) =
        scope.launch {
            bus.emit(contact.address)
        }

    fun onWalletAccountPicked(account: WalletAccount) =
        scope.launch {
            bus.emit(account.unifiedAddress)
        }
}
